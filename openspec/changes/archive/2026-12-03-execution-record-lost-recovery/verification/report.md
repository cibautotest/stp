# 验收报告

## 结论

通过（单元测试 + 编译/类型检查全绿）。内网端到端待部署后确认（见 evidence.md 第 6 节）。

## 覆盖点

| 层 | 文件 | 结果 |
|---|---|---|
| 引擎 | `src/core/orchestrator.ts` | 记录缺失抛 `NotFoundError` |
| 引擎 | `src/api/routes/status.ts` | 404/400/500 语义正确，单测 3/3 |
| 平台 | `ExecutionStatusSyncService` | 4xx 收敛 FAILED + 失败报告；5xx 保持重试，单测 2/2 |
| 平台 | `ExecuteController` | 执行机 4xx → 404，其余 502 |
| 数据 | `V20261126__recover_lost_running_executions.sql` | 无 BOM，限 30 分钟前记录 |
| 文档 | `docs/部署运行文档.md` §12 | 现象/根因/修复/排查命令 |

## 修复前后行为

| 场景 | 修复前 | 修复后 |
|---|---|---|
| 引擎重启后轮询历史 executionId | 每 10 秒一条 ERROR，用例卡在 RUNNING | 一次 WARN → 记录与用例置 FAILED，补失败报告，停止轮询 |
| 前端查询已丢失任务 | 502「Unable to get execution status」 | 404「执行任务不存在或已过期（执行机可能已重启）」 |
| 引擎内部错误 | 被当作 404「记录不存在」 | 500，平台不误判丢失 |

## 后续

- 执行记录若要跨重启保留，需单独做存储层持久化（本次未做，见 design.md 决策 1）；
- `reports.execution_id` 迁移需已在目标库执行，否则失败报告幂等去重退化为普通插入。
