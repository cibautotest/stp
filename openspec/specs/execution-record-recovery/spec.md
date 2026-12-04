# execution-record-recovery Specification

## Purpose
TBD - created by archiving change execution-record-lost-recovery. Update Purpose after archive.

## Requirements

### Requirement: 执行状态查询必须区分「记录不存在」与「引擎内部错误」

执行引擎的 `/execute/:executionId/status` SHALL：

- 执行记录不存在（内存态丢失）时返回 HTTP 404，响应体 `error = "NOT_FOUND"`，`message` 含 `执行记录不存在`；
- 参数校验失败返回 HTTP 400；
- 其他未预期异常返回 HTTP 500，`error = "INTERNAL_ERROR"`。

#### Scenario: 引擎重启后查询历史 executionId

- **WHEN** 引擎重启后平台查询一个已不存在的 `executionId`
- **THEN** 返回 404 且 `error` 为 `NOT_FOUND`
- **AND** 不得返回 500，也不得把内部错误伪装成 404

### Requirement: 平台定时同步必须收敛已丢失的执行记录

平台 `ExecutionStatusSyncService` SHALL 在执行机返回 4xx 时：

- 将对应 `execution_record.status` 置为 `FAILED`；
- 将关联 `test_cases.status` 置为 `FAILED` 并更新 `executed_at`；
- 单用例执行（无 `batchId`）额外写入一条 `FAILED` 报告，错误信息含「执行记录丢失」；
- 下一轮轮询不再包含该记录（不得无限重试）。

执行机 5xx 或网络不可达时 SHALL 保持记录 `RUNNING` 并记录错误日志，等待下个周期重试。

#### Scenario: 执行机 404 记录丢失

- **WHEN** 引擎对 `RUNNING` 记录返回 404
- **THEN** 平台把该记录与用例改为 `FAILED`，写失败报告，且不抛出异常中断整轮同步

#### Scenario: 执行机 500

- **WHEN** 引擎返回 500
- **THEN** 平台不改动任何记录状态，仅记录错误日志

### Requirement: 平台状态查询接口不得把执行机 4xx 包装成 502

`GET /api/platform/execute/{executionId}/status` SHALL 在执行机返回 4xx 时返回 404
（`error` 含「执行任务不存在或已过期」），仅在执行机 5xx/不可达时返回 502。

#### Scenario: 前端轮询已丢失的任务

- **WHEN** 前端轮询一个引擎侧已不存在的 `executionId`
- **THEN** 平台返回 404，而不是 502「Unable to get execution status」
