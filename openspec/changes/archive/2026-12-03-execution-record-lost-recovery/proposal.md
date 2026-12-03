# Proposal: 执行记录丢失后的状态收敛

## 背景（Why）

内网重新部署后，平台日志每 10 秒刷出 `[ExecutionStatusSync] Failed to sync executionId: ... 执行记录不存在: <uuid>`，
用例列表里对应用例永久停留在「执行中」。

根因：执行引擎的执行记录是内存态（`execute-service/src/store/execution-store.ts` 的 `Map`），
引擎重启/容器重建后 `executionId` 全部失效；而平台 `execution_record` 仍保留 `RUNNING` 记录。
旧实现中：

- 引擎状态路由把所有异常都映射成 404，无法区分「记录不存在」与「引擎内部错误」；
- 平台定时同步只 `log.error`，不收敛状态，导致无限重试 + 用例卡死；
- 平台状态查询接口把执行机 4xx 包成 502，前端只能提示「服务器错误」。

## 变更内容（What Changes）

- `execute-service`：`Orchestrator.getStatus` 记录不存在时抛 `NotFoundError`；
  `/execute/:id/status` 按 `AppError.statusCode` 返回（404 / 400），未知异常返回 500。
- `platform-service`：
  - `ExecutionStatusSyncService` 捕获执行机 4xx → `execution_record`、`test_case` 收敛为 `FAILED`，
    单用例场景补一条失败报告，下个周期不再重试；5xx/网络错误保持原行为（继续重试）。
  - `ExecuteController.getExecutionStatus`：执行机 4xx → 404「执行任务不存在或已过期」，其余仍为 502。
- 数据修复脚本：`V20261126__recover_lost_running_executions.sql`（一次性收敛历史残留）。

## 影响

- 执行引擎：`src/core/orchestrator.ts`、`src/api/routes/status.ts`；
- 平台：`ExecutionStatusSyncService`、`ExecuteController`、新增 SQL 脚本与单测；
- 前端：无改动（404 走既有 axios 分支）；
- 兼容性：接口路径与响应结构不变，仅状态码语义更精确；正常执行链路行为不变。
