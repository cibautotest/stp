# 验收用例：环境变量导入与导出

| # | 场景 | 步骤 / 输入 | 预期 | 覆盖点 | 代码位置 |
|---|---|---|---|---|---|
| T1 | 扩展名识别 | `vars.json` / `a.xlsx` / `b.csv` / `c.png` | json / excel / csv / unknown | 文件类型 | `variableIO.importFileKind` |
| T2 | UTF-8 + BOM | 带 `EF BB BF` 的文件 | 识别为 utf-8，内容无 BOM 残留 | 编码 | `variableIO.decodeFile` |
| T3 | GBK 回退 | 字节 `B1 E4 C1 BF` | 解出“变量”，编码标记 gbk | 编码 | 同上 |
| T4 | 分隔符探测 | `a,b` / `a;b` / `a\tb`；`"a,b";c` | `,` / `;` / `\t`；引号内不计 | 分隔符 | `variableIO.detectDelimiter` |
| T5 | CSV 解析 | 引号包裹、`""` 转义、CRLF、单元格内换行 | 三类结构均正确还原 | CSV | `variableIO.parseCsv` |
| T6 | 表格映射 | 忽略前 1 行、跳过全空行、路径 trim | 只保留有效行，行号对应源文件 | 映射 | `variableIO.mapTableRows` |
| T7 | 深合并 | `{baseUrl, 贷款:[{编号1}]}` + `{贷款:[{编号9}], 新变量}` | 数组整体替换、`baseUrl` 保留、新变量新增 | 合并 | `variableIO.mergeTrees` |
| T8 | 合并校验行 | 现有行 ∪ 导入行（覆盖路径剔除） | `offset` 指向导入行，冲突可定位到行号 | 冲突定位 | `variableIO.mergeRowsForValidation` |
| T9 | 影响统计 | 导入 2 条、其中 1 条已存在 | `{added:1, overwritten:1, leaves:2}` | 预览数字 | `variableIO.importImpact` |
| T10 | JSON 归一化 | `{"n":1,"b":true,"z":null,"arr":[1]}` | `{"n":"1","b":"true","z":"null","arr":["1"]}` | 字符串化 | `variableIO.parseJsonText` + `variableTree.normalizeTree` |
| T11 | JSON 非法 | `{a:1}` / `[1,2]` / 空文件 | 分别提示语法错误 / 顶层必须是对象 / 内容为空 | JSON 校验 | 同上 |
| T12 | 超长数字告警 | `{"id":1212345678901234567}` | 返回该字面量告警；加引号则不告警 | 精度提示 | `variableIO.unsafeNumbersInText` |
| T13 | 导出 CSV | 含中文、含逗号值 | 表头 + 一行一叶子，逗号值加引号，CRLF | 导出 | `variableIO.treeToCsv` / `csvCell` |
| T14 | 导出文件下载 | 点击导出 CSV | 文件带 BOM，Excel 打开中文正常 | 导出 | `EnvironmentEditor.onExport` |
| T15 | 空容器导出提示 | 环境含 `{}` | 导出 CSV 前二次确认 | 数据完整性 | `variableIO.hasEmptyContainer` |
| T16 | 后端归一化 | `POST /environments` 传 `{"n":2222,"f":1.5,"b":true,"z":null,"obj":{"金额":12},"arr":[1,{"k":false}]}` | 回读全为字符串，`null` 为 `"null"`，`emptyObj` 保留为 `{}` | 后端落点 | `VariablePath.normalize` |
| T17 | 归一化后取值 | `/params/resolve` 传 `${n} ${b} ${z} ${obj.金额} ${arr[1].k} ${arr[0]} ${emptyObj}` | 前六项取到字符串值，`emptyObj` 进入 unresolved | 扁平取值 | `EnvironmentService.variablesOf` |
| T18 | 列表视图编辑 | 列表新增/修改行 | 值按字符串写入树，不再有类型标签 | 类型保真移除 | `EnvironmentEditor.onRowsChanged` |
| T19 | 导入不落库 | 导入后不点保存 | 服务端数据不变 | 草稿语义 | `ImportVariablesDialog.confirm` → `applyTree` |

单测落点：`frontend/src/utils/variableIO.test.ts`(25)、`variableTree.test.ts`(18)、`backend/.../VariablePathTest`(12)。
| T20 | 下标基数探测 | 路径全为 `贷款[1]` `贷款[2]` | `suggestion=1`、`oneBased=[贷款]` | 探测 | `variableIO.detectIndexBase` |
| T21 | 混合书写不自动换算 | `贷款[0].x` + `贷记[1].y` | `suggestion=0` | 探测保守 | 同上 |
| T22 | 1 起换算 | `贷款[1].贷款编号` + base=1 | 变为 `贷款[0].贷款编号`，行号不变 | 换算 | `variableIO.shiftArrayIndices` |
| T23 | 1 起遇 [0] | base=1 且路径含 `[0]` | 该行报错，行号指向源文件 | 换算校验 | 同上 |
| T24 | 换算后可入树 | 换算结果交给 `buildTree` | `firstError=null` | 闭环 | `variableTree.buildTree` |
| T25 | 空数组跳号文案 | 列表视图输入 `贷款[1].x` | 提示"还是空的（应从 [0] 开始）…导入时可选择从 1 开始" | 文案 | `VariableTree.buildTree` |