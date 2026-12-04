# Design: execution-polling-unify

## D1 分三层，核心可单测

```
api/cases.ts            getExecutionStatus(executionId)        请求薄封装，skipErrorToast
        │ 注入
composables/useExecutionPoller.ts                              组件用：polling 状态、stop()、作用域销毁自动中止
        │ 调用
utils/executionPolling.ts   pollExecution(fetchStatus, opts)    纯逻辑：串行循环、终态判定、失败分类、超时
```

核心不 import 任何请求库，`fetchStatus` 与 `sleep` 都由参数注入，单测用假的 sleep 瞬间跑完 100 次轮询。

## D2 统一后的规则

| 项 | 规则 | 与旧实现的差异 |
|---|---|---|
| 间隔 / 上限 | 3 秒 × 100 次（5 分钟） | 不变 |
| 请求方式 | 串行：上一次返回后才等下一个间隔 | 详情页不再重叠 |
| 终态 | `completed` / `failed` / `cancelled` | 详情页、创建并执行新增 `cancelled` |
| 平台 4xx（400 / 404） | 确定结论，立即结束为 `expired`，透出后端文案 | 旧实现忽略或误报为网络错误 |
| 其它请求失败 | 连续 3 次才判为 `network_error`，单次失败继续 | 调试：不再一次失败即整体失败；详情页：连续失败不再拖到超时 |
| 超时 | `timeout`，文案含等待秒数与次数 | 不变 |
| 中止 | 传入 `AbortSignal`，等待期间或请求返回后结束为 `aborted` | 新增 |

结果类型 `PollOutcome`：`completed | failed | cancelled | expired | timeout | network_error | aborted`。

## D3 为什么 400 / 404 是确定结论

`ExecuteController.getExecutionStatus` 的返回：

| 情况 | HTTP | 文案 |
|---|---|---|
| 平台无此执行记录 | 404 | Execution task not found or expired |
| 执行机 4xx（重启后内存态丢失） | 404 | 执行任务不存在或已过期（执行机可能已重启） |
| 记录缺执行机地址 | 400 | Execute service URL is missing |
| 执行机 5xx / 连接失败 | 502 | Unable to get execution status |

前三类再轮询也不会变，直接结束；502 与网络错误是临时故障，重试。

## D4 请求不弹全局提示

`axios.ts` 的拦截器对 4xx / 5xx 会弹全局 `ElMessage`。轮询每 3 秒一次，会刷屏。`getExecutionStatus` 带 `skipErrorToast: true`，错误文案改由轮询结果统一给出。其它接口行为不变。

## D5 `useExecutionPoller` 的状态归属

`run()` 每次新建一个 `AbortController` 作为本轮的"归属凭证"；`finally` 里只有当当前凭证仍是自己时才复位 `polling`。`stop()` 只发中止信号、不清凭证，复位一律交给对应那一轮的 `finally`，这样"停止后立刻重新发起"时旧一轮不会把新一轮的 `polling` 误置为 false。

这个归属关系是被单测逼出来的：第一版 `stop()` 里顺手把凭证清空，`finally` 判断失败，`polling` 永远停在 `true`。

## D6 调用方映射

**详情页**：`aborted` 直接返回（组件已卸载或已重新发起）；其余结果统一先解除"执行中"并刷新执行结果，再按结果给提示。超时文案由"执行状态轮询超时"改为带等待时长的具体说明。

**创建并执行（store）**：`completed` / `failed` / `cancelled` 仍回调后端更新用例状态（原来 `cancelled` 不回调）；超时仍额外触发一次 `failed` 状态回调以保持创建页日志；新增 `expired` 错误类型，创建页对应提示"用例保存成功，但执行任务已失效"。

**创建页调试**：`expired` / `network_error` 带出具体原因，不再是一句"调试失败"。

创建页的两个调用方会在后续 `create-page-simplify` 变更中随调试与"创建并执行"入口一起移除，届时只需删除调用代码。

## D7 约束

- 三处调用方的用户可见文案与后续动作（回调后端、刷新详情、日志）保持不变，仅新增 `cancelled` / `expired` 的处理
- 不改后端接口
