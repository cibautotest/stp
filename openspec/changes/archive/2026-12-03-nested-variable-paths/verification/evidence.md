# 验证证据：嵌套 JSON 变量与路径占位符

验证时间：2026-12-01 / 环境：本机（JDK 11 `C:\Program Files\Java\jdk-11.0.32`、Node 18+、容器 MySQL `uitest`）

## 1. 编译与静态检查

| 项 | 命令 | 结果 |
|---|---|---|
| 后端主代码 | `mvn -q -pl platform-service -am compile -DskipTests` | 退出码 0（无输出） |
| 后端测试代码 | `mvn -q -pl platform-service -am test-compile -DskipTests` | 退出码 0 |
| 执行引擎 | `npx tsc --noEmit` | 退出码 0 |
| 执行引擎构建 | `npm run build` | 退出码 0（dist 已更新） |
| 前端构建 | `npm run build` | `✓ built in 21.03s`，仅 chunk 体积提示（既有告警） |

## 2. 单元测试

| 层 | 命令 | 结果 |
|---|---|---|
| 后端全量 | `mvn -pl platform-service test` | **Tests run: 168, Failures: 0, Errors: 0** |
| 引擎全量 | `npx vitest run` | **Test Files 7 passed / Tests 84 passed** |
| 前端工具 | `npx vitest run src/utils` | **Test Files 5 passed / Tests 63 passed** |

新增 / 重写的用例：`VariablePathTest`(10)、`PlaceholderScannerTest`(11)、`ParameterServiceTest`(13)、`EnvironmentServiceTest`(15，含嵌套与深度超限)、`NlpParameterizationServiceTest`(27，含数组折叠与 `[1]` 下标接受)、`variableTree.test.ts`(17)、`placeholder.test.ts`(20)、`execute-service/test/placeholder.test.ts`(25)。

## 3. 数据库迁移

```
docker exec ... mysql uitest -e 'ALTER TABLE environments MODIFY COLUMN variables LONGTEXT;'
SHOW COLUMNS FROM environments  →  variables  longtext  YES  NULL
```

> 注意：`V20261202__nested_variables.sql` 内带中文 COMMENT，用 `mysql <file` 时需加 `--default-character-set=utf8mb4`，否则报 1064。

## 4. API 实测（新版 platform-service 起在 8082，连同一容器 MySQL）

登录：`POST /api/platform/auth/login` `sysadmin/admin123` → 200，role=sysadmin。

**T1 创建嵌套变量环境** → 201

```
POST /api/platform/environments
{"projectId":"2090...","name":"嵌套变量验证","baseUrl":"http://verify.local",
 "variables":"{\"贷款\":[{\"贷款编号\":\"1212\",\"贷款金额\":2222,\"贷款期限（月）\":\"3333\",\"主贷人\":{\"姓名\":\"444\"}}],\"custName\":\"张三\"}"}
→ id=2127777817174286338；回读 variables 保留 2222 为数字
```

**T2 / T3 非法输入** → 400

```
{"error":"变量名不能包含字符 '('：贷款(月)（禁止 .[]()\"'`\\${}）"}
{"error":"环境变量必须是 JSON 对象（顶层不能是数组或标量）"}
```

**T4–T9 占位符解析** → `POST /api/platform/params/resolve`

```
values:
  贷款[0].贷款编号 = 1212
  贷款[0].主贷人.姓名 = 444
  贷款[0].贷款金额 = 2222      （数字按字符串下发）
  custName = 张三
unresolved: 贷款[0].主贷人 / 贷款[3].贷款编号 / 贷款[01].贷款编号 / nope
unresolvedReasons:
  贷款[01].贷款编号 = "语法非法：数组下标不能有前导零：01"
  其余 = "路径不存在或无值"
levels: 仅 {override, env} 两级（用例默认值层已移除）
转义 $${custName} 未进入 values / unresolved
```

**T10–T12 用例与执行**

```
POST /api/platform/cases {..., "environmentId":"2127777817174286338","nlp":"...${贷款[0].贷款编号}..."} → 201 caseId=2127778131881304065
test_cases 行：environment_id=2127777817174286338，params=NULL（不再写入）

POST /api/platform/execute/cases/2127778131881304065 → {"executionId":"9eed8a99-..."}
execution_record 行：environment_id=2127777817174286338
                     params_snapshot={"贷款[0].贷款编号":"1212"}
```

实测后已通过 API 删除该用例与环境，测试数据未留在库中。

## 5. 未覆盖项（明确说明）

- **端到端浏览器执行**：执行引擎 3001 上跑的是改造前的 dist，直连执行会因旧正则不识别路径占位符而原样输出 `${...}`（预期行为，见 design「旧引擎混部」）。引擎侧逻辑由 `npx tsc` + 25 条 Vitest 用例覆盖，未在本次做浏览器端到端。
- **前端交互**：双视图切换、补全下拉、红黄标记的交互效果未做自动化，仅通过 `npm run build` + 纯函数单测覆盖逻辑；建议部署后人工点一遍环境编辑器。
