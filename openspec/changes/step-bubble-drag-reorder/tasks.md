# Tasks: step-bubble-drag-reorder

- [x] 1. 在 `stepBubbles.ts` 新增 `dropStep` 纯函数与 `DropPosition` 类型
- [x] 2. 在 `stepBubbles.test.ts` 补充拖拽排序用例（向下 / 向上、前 / 后、原位与越界）
- [x] 3. 在 `StepBubbles.vue` 增加拖动手柄、原生拖拽事件处理与放置指示线样式
- [x] 4. 前端 `vitest` 单测通过、`vue-tsc --noEmit` 通过、改动文件 `ReadLints` 零诊断
- [x] 5. Playwright 在详情页实际拖动步骤气泡并保存，验证 DOM 顺序与落库 NLP 顺序一致
- [x] 6. 清理探测用例与临时验证文件（含临时启动的 Vite dev server）
