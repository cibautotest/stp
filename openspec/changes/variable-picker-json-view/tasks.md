# Tasks: variable-picker-json-view

- [x] 1. `utils/variablePicker.ts` 新增 `pickerJsonText`、`buildJsonViewLines` 纯函数并补单测
- [x] 2. `VariablePickerDialog.vue` 增加 列表 / JSON 视图切换（默认列表，打开时重置）
- [x] 3. JSON 视图行渲染：对象 / 数组节点点击折叠展开，折叠态显示 `{ … }` / `[ … ]`
- [x] 4. JSON 视图叶子节点点击直接引用（emit pick 并关闭弹窗）
- [x] 5. JSON 工具条：展开全部 / 折叠全部 / 复制 JSON
- [x] 6. 前端全量 Vitest 与 `vue-tsc --noEmit` 通过
- [x] 7. verification 资产归档（test-cases / evidence / report）
