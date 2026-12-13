# Test Cases: execution-polling-unify

## 单元测试（Vitest，`frontend/src/utils/executionPolling.test.ts`）

`sleep` 注入为立即返回，不真正等待；`fetchStatus` 用 `vi.fn()` 按次序返回。前端全量 10 个文件 126 例通过（本次新增 12 例）。

| # | 用例 | 输入 | 预期 | 方法 |
|---|---|---|---|---|
| U1 | 终态判定 | completed / failed / cancelled / queued / running | 前三者返回对应结果，后两者返回 null | `outcomeForStatus > completed / failed / cancelled 是终态…` |
| U2 | 超时文案 | 100 次 × 3000ms | "执行超时：已等待 300 秒（100 次轮询），任务未在预期时间内完成" | `describePollTimeout > 给出等待秒数与轮询次数` |
| U3 | 正常轮询过程 | queued(第 2 位) → running → completed | 结果 completed、polls=3；`onUpdate` 收到 3 次且带 queuePosition；每次请求前等待 3000ms | `pollExecution > 每次轮询前等待一个间隔…` |
| U4 | 取消是终态 | cancelled | 只请求 1 次即结束 | `pollExecution > cancelled 是终态…` |
| U5 | 单次失败容忍 | 502 → running → completed | 结果 completed、polls=3 | `pollExecution > 单次请求失败不打断…` |
| U6 | 连续失败上限 | 每次 502 | network_error、polls=3，文案含原始错误与"请检查执行服务是否运行" | `pollExecution > 连续失败达到上限…` |
| U7 | 404 是确定结论 | 404 + 后端文案 | expired、polls=1，只请求 1 次，透出后端文案 | `pollExecution > 平台返回 404…` |
| U8 | 轮询上限 | 一直 running | timeout、polls=100，请求 100 次 | `pollExecution > 达到最大轮询次数…` |
| U9 | 等待期间中止 | sleep 中触发 abort | aborted，未发起任何请求 | `pollExecution > 等待期间被中止…` |
| U10 | 请求串行 | 第一次请求挂起 | 挂起期间请求次数保持 1；放行后才发第二次 | `pollExecution > 请求串行…` |
| U11 | 组件卸载中止 | 作用域 stop | 结果 aborted，`polling` 复位 false | `useExecutionPoller > 轮询进行中 polling 为 true…` |
| U12 | 手动停止 | `poller.stop()` | 结果 aborted，`polling` 复位 false | `useExecutionPoller > stop() 中止当前轮询` |

## 类型与静态检查

| # | 检查 | 结果 |
|---|---|---|
| S1 | `vue-tsc --noEmit` | exit 0 |
| S2 | `read_lints`：`executionPolling.ts` 及测试、`useExecutionPoller.ts`、`stores/cases.ts`、`api/cases.ts`、`views/detail/index.vue`、`views/create/index.vue` | 0 错误 |

## 端到端（对应 tasks.md 第 10 项；结果见 evidence.md）

| # | 前置 | 步骤 | 预期 | 结果 |
|---|---|---|---|
| E1 | 用例有可用测试地址，执行机已启动 | 详情页点"执行"，等待 | "执行中"期间无重复请求重叠；完成后提示"执行完成"并刷新执行结果 | 通过（成功 6 次、失败 1 次；请求是否重叠未取得运行时证据） |
| E2 | 同上 | 执行中点取消 | 约 3 秒内解除"执行中"并提示取消，不再等 5 分钟 | 未验证（引擎对已开始的用例无法取消；mock 未生效） |
| E3 | 停掉执行机（3001） | 详情页点"执行" | 约 9 秒（3 次间隔）内提示"执行状态查询失败…请检查执行服务是否运行"，期间无全局错误弹窗 | 未验证（mock 未生效） |
| E4 | 平台重启或执行记录不存在 | 用不存在的 executionId 请求状态接口 | 轮询立即结束，提示后端的"执行任务不存在或已过期…" | 平台 404 响应已实测；界面表现未验证 |
| E5 | 创建页 | 调试一个用例到完成 | 日志依次出现"调试任务排队中…"/"正在调试执行…"与"调试执行完成" | 已作废：创建页调试入口在 `create-page-simplify` 变更中移除 |
