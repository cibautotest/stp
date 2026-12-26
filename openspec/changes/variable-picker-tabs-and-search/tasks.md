# Tasks: variable-picker-tabs-and-search

- [x] 1. `utils/placeholder.ts` 新增 `searchVariableCandidates` 模糊搜索纯函数并补单测
- [x] 2. `components/code/placeholder-extension.ts` 补全源支持搜索词，注入首弹顶部搜索框（回车插入 / Esc 关闭 / 无匹配提示 / 关闭清空）并补单测
- [x] 3. `utils/variablePicker.ts` 新增 `splitPickerSources` 来源拆分纯函数并补单测
- [x] 4. `VariablePickerDialog.vue` 用例变量 / 环境变量双页签（列表 + JSON），JSON 根节点去掉 case / env 外壳
- [x] 5. 前端 `npm test`（32 个测试文件 / 331 条用例）与 `npm run type-check` 通过
- [x] 6. verification 资产（test-cases / evidence / report）记录单测与类型检查证据
- [ ] 7. 用户自行进行页面级端到端验收（首弹搜索框与变量弹窗页签交互）
