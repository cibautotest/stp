# Tasks: execution-polling-unify

## 实现

- [x] 1. `utils/executionPolling.ts`：`pollExecution` / `outcomeForStatus` / `classifyRequestError` / `describePollTimeout`
- [x] 2. `composables/useExecutionPoller.ts`：`polling` 状态、`run` / `stop`、作用域销毁自动中止
- [x] 3. `api/cases.ts`：`getExecutionStatus`（`skipErrorToast`）
- [x] 4. 详情页 `views/detail/index.vue` 接入统一实现，移除 `setInterval` 版本
- [x] 5. 创建并执行 `stores/cases.ts` `runCaseAsync` 接入统一实现
- [x] 6. 创建页调试 `views/create/index.vue` `handleDebug` 接入统一实现（该入口随后在 `create-page-simplify` 变更中随创建页重写移除）

## 测试

- [x] 7. 单测（red → green）：`utils/executionPolling.test.ts` 12 例
- [x] 8. `vue-tsc --noEmit` 通过，改动文件 `read_lints` 零错误
- [x] 9. 前端全量单测 126 例通过
- [x] 10a. 端到端：详情页真实执行 → 成功 / 失败均出结论并复位；平台对不存在任务的 404 响应已实测
- [ ] 10b. 端到端：取消终态、连续查询失败在详情页上的表现（引擎对已开始的用例无法取消，浏览器工具的状态码拦截未生效，待换用可 mock 状态码的工具）
