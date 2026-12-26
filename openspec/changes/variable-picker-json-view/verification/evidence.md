# 验证证据：variable-picker-json-view

- `npx vitest run`：29 个测试文件、293 条用例全部通过（`variablePicker.test.ts` 14 条 + `placeholder-extension.test.ts` 3 条等）。
- `npx vue-tsc --noEmit`：退出码 0，无类型错误。
- 改动文件：`frontend/src/utils/variablePicker.ts`、`frontend/src/utils/variablePicker.test.ts`、`frontend/src/components/common/VariablePickerDialog.vue`；另含来源标签缺陷修复的 `frontend/src/components/code/placeholder-extension.ts` 与测试。
- 后端 / 执行引擎：无改动，未运行后端编译与引擎类型检查。
