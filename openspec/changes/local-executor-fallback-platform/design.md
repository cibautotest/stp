# Design: 本地执行机不可达时自动回退平台节点

## Context

`ExecutionDispatcher` 是全平台执行入口的唯一分支点：

- `dispatch(command)`：按项目 / 用例执行配置 / 用户个人地址解析 `Route.LOCAL` 或 `Route.PLATFORM`；预创建报告后分别走 `dispatchToLocal` 或 `dispatchToPlatform`。
- `assertExecutable`：批量 / 计划 / 定时任务在提交前做的配置校验。

本地链路当前直接 `resolve` 地址并 `asyncExecute`，任何异常都会让本次提交失败（批量 / 计划中该条记为提交失败并生成失败报告）。平台链路为：校验镜像 + 模型 → 预生成 executionId → 创建/复用批次作业 → 追加作业项 → 写 PENDING 账本 → 单用例立即封口。

## Decisions

### D1 回退触发条件

仅在本地派发阶段发生以下两类“不可用”时回退：

1. `ExecuteServiceUrlResolver.resolve` 抛 `IllegalArgumentException`（未配置执行机地址）；
2. `ExecuteServiceGateway.asyncExecute` 抛 `RuntimeException`，且异常原因链中出现 `ResourceAccessException` 或 `IOException`（连接拒绝、连接超时、读取超时、DNS 失败、连接重置等）。

以下情况**不回退**：

- 本地执行机可达但返回 HTTP 4xx/5xx（`HttpStatusCodeException` 等）——执行机已响应，转平台可能重复执行，保持原有失败语义；
- 本地返回响应但 `executionId` 为空——保持原有 `Execute service 返回无效` 错误；
- 平台节点未就绪（`requirePlatformReady` 抛错：未发布镜像 / 未配置模型）——记录告警并抛出原始本地错误，避免掩盖本地故障；
- 非派发阶段的异常（报告绑定、账本写入等）不回退。

平台就绪校验复用 `requirePlatformReady()`，与直接走平台节点的条件一致。

### D2 超时设置

`ExecuteServiceGateway` 使用 `SimpleClientHttpRequestFactory`：连接超时 3 秒、读取超时 30 秒。原因：不可达地址（如被防火墙丢包）默认会等待系统 TCP 超时（可能数分钟）才抛异常，无法及时回退；30 秒读取超时覆盖状态查询、取消与合并报告的正常响应时间。

### D3 报告、账本与执行 ID

回退发生在 `prepareReport` 之后、本地未产生任何执行记录之前：

- 预创建报告继续使用，`bindReportExecutionId(command, executionId)` 绑定平台预生成的 32 位 executionId；
- 新增记录：`execution_record.status=PENDING`、`job_id` 非空、`execute_service_url` 为空（平台链路记录）；
- 远端执行结果回调、报告上传、日志/步骤上报均走平台节点链路，无需额外处理。

### D4 批次场景

本地批次占位作业（`engine_version` 为空、`status=SUCCESS`、`sealed=1`，用于本地链路批次收尾统计）有两个处理点：

1. **创建时机后移**：`dispatchToLocal` 改为在 `asyncExecute` 成功、准备写记录前才创建占位作业。这样本地连不上直接回退时不会留下占位作业，回退平台直接创建新的平台批次作业。
2. **已有占位作业升级**：同一批次此前已有本地成功用例时，`dispatchToPlatform` 若发现 `findBatchJob(batchId)` 返回 `engine_version` 为空的作业，调用 `JobQueueService.promoteLocalBatchJob` 原地升级：写入当前镜像、`status=QUEUED`、`sealed=0`，保留 `planId`、`expectedTotal`、`maxRuntimeSec`（600 秒余量，追加用例时继续累加超时），后续用例追加到同一作业，批次结束时由 `sealBatch` 统一封口，批次收尾按最新平台作业合并报告。

### D5 提交前校验

`assertExecutable` 在本地方式下：

- 能解析出地址：直接通过（不探测连通性，连通失败在派发阶段兜底）；
- 无法解析出地址：尝试 `requirePlatformReady()`；平台就绪则视为可执行，否则抛“未配置执行机；平台节点不可用：<平台原因>”。

### D6 实际生效链路

`DispatchCommand` 增加 `effectiveRoute`，由 `dispatchToPlatform` / 本地成功分支写入。`DebugExecutionService` 不再预先调用 `resolveRoute` 判断，而是按 `command.getEffectiveRoute()` 决定是否缓存本地地址（回退平台后取消走平台作业取消链路）。

## 改动清单

| 层 | 文件 | 改动 |
|---|---|---|
| 后端 | `backend/platform-service/src/main/java/com/smarttesting/platform/service/ExecutionDispatcher.java` | 本地派发失败自动回退、不可达判定、批次占位作业升级调用、预校验与 `effectiveRoute` |
| 后端 | `backend/platform-service/src/main/java/com/smarttesting/platform/service/JobQueueService.java` | 新增 `promoteLocalBatchJob` |
| 后端 | `backend/platform-service/src/main/java/com/smarttesting/platform/service/ExecuteServiceGateway.java` | RestTemplate 连接/读取超时 |
| 后端 | `backend/platform-service/src/main/java/com/smarttesting/platform/service/DebugExecutionService.java` | 按实际生效链路记录本地地址 |
| 后端单测 | `ExecutionDispatcherTest.java`、`JobQueueServiceTest.java` | 回退成功/失败/不误回退/批次升级/预校验用例 |

## Risks

- 本地执行机在收到请求后超时（已接受任务但响应超时）时，回退可能造成本地与平台各执行一次；当前以连接失败（拒绝/超时）优先保证可用性，30 秒读取超时已限制窗口。
- 同批次若本地成功与回退平台并存，批次合并报告由平台作业生成，本地成功用例的报告不参与合并；属于混合链路边界，不改变现有单链路主流程。
- 回退后报告的 `executionConfig` 快照仍记录用户选择的执行方式（LOCAL），实际链路可从 `execution_record.job_id` / `execute_service_url` 区分。
