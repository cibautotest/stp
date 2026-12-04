# Tasks: execution-polling-unify

## 实现

- [x] 1. `utils/executionPolling.ts`：`pollExecution` / `outcomeForStatus` / `classifyRequestError` / `describePollTimeout`
- [x] 2. `composables/useExecutionPoller.ts`：`polling` 状态、`run` / `stop`、作用域销毁自动中止
- [x] 3. `api/cases.ts`：`getExecutionStatus`（`skipErrorToast`）
- [x] 4. 详情页 `views/detail/index.vue` 接入统一实现，移除 `setInterval` 版本
- [x] 5. 创建并执行 `stores/cases.ts` `runCaseAsync` 接入统一实现
- [x] 6. 创建页调试 `views/create/index.vue` `handleDebug` 接入统一实现

## 测试

- [x] 7. 单测（red → green）：`utils/executionPolling.test.ts` 12 例
- [x] 8. `vue-tsc --noEmit` 通过，改动文件 `read_lints` 零错误
- [x] 9. 前端全量单测 126 例通过
- [ ] 10. 端到端（需本机服务启动后执行）：详情页真实执行一次到出结论；取消执行后页面立即解除"执行中"；执行机停掉时详情页在约 9 秒内给出网络错误提示且无全局弹窗刷屏
