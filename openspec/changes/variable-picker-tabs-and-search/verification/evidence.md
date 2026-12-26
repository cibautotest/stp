# 验证证据：variable-picker-tabs-and-search

- 前端全量单测：`cd frontend && npm test` → 32 个测试文件、331 条用例全部通过（退出码 0）。
- 相关用例定向回归：`npx vitest run src/utils/variablePicker.test.ts src/utils/placeholder.test.ts src/components/code/placeholder-extension.test.ts` → 3 个测试文件、48 条用例全部通过（退出码 0）。
- 前端类型检查：`cd frontend && npm run type-check`（`vue-tsc --noEmit`）→ 退出码 0，无类型错误。
- 改动文件：
  - `frontend/src/utils/placeholder.ts`
  - `frontend/src/utils/placeholder.test.ts`
  - `frontend/src/components/code/placeholder-extension.ts`
  - `frontend/src/components/code/placeholder-extension.test.ts`
  - `frontend/src/utils/variablePicker.ts`
  - `frontend/src/utils/variablePicker.test.ts`
  - `frontend/src/components/common/VariablePickerDialog.vue`
- 页面级端到端验收：按用户要求未代跑，由用户自行验证；后端 / 执行引擎无改动，未运行后端编译与引擎类型检查。
