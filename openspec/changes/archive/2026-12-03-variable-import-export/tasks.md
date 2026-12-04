# 任务：环境变量导入与导出

## 1. 后端归一化

- [x] 1.1 `VariablePath.normalize`：标量叶子 → 字符串（`null` → `"null"`），空对象/空数组保持，返回新结构
- [x] 1.2 `EnvironmentService.normalizeVariables` 写库前归一化再校验（值长度在归一化后校验），`variablesOf` 先归一化再扁平化
- [x] 1.3 `VariablePathTest` 补 normalization 用例（数字/布尔/null/嵌套/空容器/不修改入参）

## 2. 前端纯函数

- [x] 2.1 `utils/variableTree.ts`：新增 `normalizeTree`/`leafText`，删除 `typedValueOf`/`rawValueAt`/`LeafRow.raw`，`flattenLeaves` 把 `null` 当文本 `"null"`
- [x] 2.2 `utils/variableIO.ts`：扩展名判定、编码探测、分隔符探测、`parseCsv`、`mapTableRows`、列字母互转、`mergeTrees`、`importImpact`、`mergeRowsForValidation`、`parseJsonText`、`unsafeNumbersInText`、`treeToCsv`/`treeToJson`/`hasEmptyContainer`/`exportFileName`
- [x] 2.3 `variableIO.test.ts`（25 条）+ `variableTree.test.ts` 归一化用例更新

## 3. 交互

- [x] 3.1 `ImportVariablesDialog.vue`：拖拽选文件、表格映射与预览（前 200 行、列高亮）、JSON 摘要、合并方式、逐行错误、确认导入
- [x] 3.2 `EnvironmentEditor.vue`：工具栏「导入 / 导出 ▾」、`applyTree` 写草稿、导出下载（CSV 带 BOM / JSON）、JSON 视图字符串化提示与保存回显、`opaqueTip` 只针对空容器
- [x] 3.3 新增依赖 `xlsx@0.18.5`，动态 `import()` 不进首屏

## 4. 验证

- [x] 4.1 后端 `mvn -pl platform-service -am test`（168 tests 全绿）
- [x] 4.2 前端 `vitest run`（96 tests 全绿）+ `npm run build`
- [x] 4.3 API 实测：含数字/布尔/null/嵌套/数组的环境保存后全部为字符串；`/params/resolve` 取值正确、空对象进入 unresolved
- [x] 4.4 写入 `verification/`（test-cases.md / evidence.md / report.md）
- [ ] 4.5 部署后人工回归：环境编辑器「导入」上传 CSV(GBK) 与多 sheet Excel、导出 CSV 用 Excel 打开、导出的 CSV 原样导回

## 5. 数组下标基数（2026-12-02 新增，仅导入期换算）

- [x] 5.1 `variableIO.detectIndexBase`：按"数组父路径 → 下标集合"探测疑似 1 起编号
- [x] 5.2 `variableIO.shiftArrayIndices`：1 起模式把所有 `[n]` 减 1，`[0]` 按行号报错
- [x] 5.3 导入弹窗：「数组下标」下拉、自动探测预选 + 提示、换算示例（原路径 → 换算后）、换算错误并入逐行校验
- [x] 5.4 `buildTree` 跳号文案追加"1 起编号"指引；数组为空文案由 `下标 0--1` 改为"还是空的（应从 [0] 开始）"
- [x] 5.5 单测：探测（全 1 / 含 0 / 混合 / 嵌套 / 无数组）、换算（0 起原样 / 1 起减 1 / `[0]` 报错 / 换算后可 buildTree）
- [x] 5.6 前端 `vitest run`（95 tests）与 `npm run build` 通过