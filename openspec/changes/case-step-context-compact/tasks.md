# Tasks: case-step-context-compact

- [x] 1. 新增 `hasStepMeta` 判定，无标签时不渲染 `.bubble-head`
- [x] 2. 上下文入口改为 20×20 纯图标按钮，与步骤操作按钮一起放入气泡右上角悬浮工具组 `.bubble-tools`
- [x] 3. 补充 `.bubble-tools` / `.bubble-ctx-btn` / `.bubble-actions` 样式，悬浮、聚焦、编辑时显示
- [x] 4. 验证：`vue-tsc --noEmit`、`vitest run`、`vite build`、IDE 诊断、Playwright 实测布局与上下文编辑并留存截图
