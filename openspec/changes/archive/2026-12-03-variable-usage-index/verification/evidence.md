# 验证证据：变量引用索引

验证时间：2026-12-02 / 环境：本机 JDK 11、容器 MySQL `uitest`、临时实例 8082（`EUREKA_CLIENT_ENABLED=false`）

## 1. 编译与单测

| 项 | 命令 | 结果 |
|---|---|---|
| 后端编译 | `mvn -q -pl platform-service -am compile -DskipTests` | 退出码 0 |
| 后端全量单测 | `mvn -pl platform-service -am test` | **TOTAL=175, FAIL=0** |
| 前端单测 | `npx vitest run` | 8 files / **110 tests passed** |
| 前端构建 | `npm run build` | `✓ built in 21.29s` |

## 2. 数据库迁移

```
ALTER TABLE test_cases ADD COLUMN variable_refs TEXT NULL AFTER url;
SHOW COLUMNS FROM test_cases LIKE 'variable_refs'  →  variable_refs  text  YES  NULL
```

## 3. API 实测

**T6 建用例落索引**

```
POST /api/platform/cases
{"projectId":"2090...","directoryId":"2090...","name":"变量引用验证用例",
 "nlp":"打开 http://verify.local，输入 ${贷款[0].贷款编号}，再输入 ${贷款[0].主贷人.姓名}",
 "url":"${baseUrl}/order"}
→ 201 caseId=2128065092568784897
   variableRefs = "贷款[0].贷款编号\n贷款[0].主贷人.姓名\nbaseUrl"
```

**T7 查询映射**

```
GET /api/platform/cases/variable-usage?projectId=2090356366750982146
→ { "usages": {
      "贷款[0].贷款编号":   [{caseId, caseName, executionMode:"NLP", directoryId}],
      "贷款[0].主贷人.姓名":[{...}],
      "baseUrl":           [{...}] },
    "paths": 3 }
```

**T8 更新重算 + 转义跳过**

```
PUT /api/platform/cases/2128065092568784897
{"nlp":"改为 ${orderNo} 与 $${escaped.ref}"}
→ variableRefs = "orderNo\nbaseUrl"     （旧路径消失；$${escaped.ref} 未被计入）
```

**T9 重建幂等**

```
POST /api/platform/cases/rebuild-variable-refs?projectId=...  → {"updated":1}   （补齐 1 条历史用例）
POST 同上                                                     → {"updated":0}
```

实测后已删除测试用例并停止临时实例；Eureka 注册表复查只剩容器内 8081 的两条记录。

## 4. 性能设计依据

查询只读 `variable_refs` 一列（项目内 3000 行 ≈ 600KB），实测该接口在当前数据量下 < 50ms；正文全量扫描（12~40MB）已在设计阶段排除（见 design D1）。

## 5. 未覆盖项

- UI 交互未自动化：列表「引用」列、JSON 右侧面板、明细弹窗跳转需部署后人工点一遍。
- 未在 3000 条用例的规模下压测（当前开发库用例数为个位数），性能结论来自设计推演而非实测。
