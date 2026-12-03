# 验证证据：环境变量导入与导出

验证时间：2026-12-01 / 环境：本机 JDK 11、Node 18+、容器 MySQL `uitest`

## 1. 编译与构建

| 项 | 命令 | 结果 |
|---|---|---|
| 后端测试编译 | `mvn -pl platform-service -am test` | 退出码 0 |
| 前端单测 | `npx vitest run` | 7 files / **96 tests passed** |
| 前端构建 | `npm run build` | `✓ built in 24.70s`，产出独立 chunk `xlsx-*.js 429.03 kB / gzip 143.08 kB` |

## 2. 单元测试

| 层 | 文件 | 用例数 |
|---|---|---|
| 后端 | `util/VariablePathTest`（新增 `normalize` / `normalizeThenFlatten`） | 12 |
| 前端 | `utils/variableIO.test.ts` | 25 |
| 前端 | `utils/variableTree.test.ts`（改写“类型保真”为“归一化”） | 18 |
| 合计 | 后端 168 / 前端 96 | 全绿 |

## 3. API 实测（临时实例 8082，`EUREKA_CLIENT_ENABLED=false` 不注册 Eureka）

**T16 保存归一化**

```
POST /api/platform/environments
{"projectId":"2090...","name":"导入导出验证",
 "variables":"{\"n\":2222,\"f\":1.5,\"b\":true,\"z\":null,\"obj\":{\"金额\":12},\"emptyObj\":{},\"arr\":[1,{\"k\":false}]}"}
→ 201 id=2127795477136072705
回读 variables：
{"n":"2222","f":"1.5","b":"true","z":"null","obj":{"金额":"12"},"emptyObj":{},"arr":["1",{"k":"false"}]}
```

**T17 归一化后的扁平取值**

```
POST /api/platform/params/resolve
texts = ["${n} ${b} ${z} ${obj.金额} ${arr[1].k} ${emptyObj} ${arr[0]}"]
→ values: n=2222, b=true, z=null, obj.金额=12, arr[1].k=false, arr[0]=1
→ unresolved: ["emptyObj"]，原因「路径不存在或无值」
```

实测后已删除该环境并停止临时实例；Eureka 注册表复查只剩容器内 8081 的两条记录。

## 4. 前端纯函数证据（Vitest 输出摘要）

- 编码：UTF-8 / UTF-8+BOM / GBK（`B1 E4 C1 BF` → “变量”）/ UTF-16LE 四种路径全部命中预期
- CSV：`"a,b"`、`他说道""你好"""`、`x\r\ny` 三类单元格正确还原
- 合并：`{baseUrl, 贷款:[{编号:'1',姓名:'甲'}]}` + `{贷款:[{编号:'9'}]}` → 数组整体替换（`姓名` 不残留）、`baseUrl` 保留
- 导出：`treeToCsv` 输出 `变量名,变量值\r\nbaseUrl,http://uat\r\n贷款[0].贷款编号,1212\r\n贷款[0].备注,"含,逗号"`
- 文件名：`SIT/A 环境` + 2026-12-01 09:05 → `SIT_A_环境-变量-20261201-0905.csv`

## 5. 未覆盖项

- **浏览器交互未做自动化回归**：拖拽上传、预览表列高亮、sheet/分隔符切换、导出下载的 UI 表现需人工验证（逻辑已由纯函数单测覆盖，构建通过）。
- **真实 Excel 文件解析**：`xlsx` 解析路径由 `npm run build` 与代码审查确认，未在自动化环境中构造 `.xlsx` 样本（Vitest 未覆盖 SheetJS 调用）。

## 6. 数组下标基数换算（2026-12-02 追加）

```
Vitest: src/utils/variableIO.test.ts → 31 tests passed（新增 6 条）
  - 探测：全 1 起 → suggestion=1；含 0 → 0；混合 → 0；嵌套数组分别统计；无数组 → 0
  - 换算：base=0 原样；base=1 全部 -1 且行号不变；[0] 报错带行号；换算后 buildTree.firstError=null
前端全量：6 files / 95 tests passed；npm run build ✓ built in 22.94s
read_lints：ImportVariablesDialog.vue / variableIO.ts 零错误
```