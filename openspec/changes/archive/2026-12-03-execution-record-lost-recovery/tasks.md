# Tasks: 执行记录丢失后的状态收敛

## 实现

- [x] 引擎：`Orchestrator.getStatus` 记录缺失抛 `NotFoundError`（404 语义）
- [x] 引擎：`/execute/:id/status` 按 `AppError.statusCode` 返回，未知异常 500
- [x] 平台：`ExecutionStatusSyncService` 捕获执行机 4xx → 记录/用例收敛 FAILED + 失败报告
- [x] 平台：`ExecuteController.getExecutionStatus` 执行机 4xx → 404（其余保持 502）
- [x] 数据修复脚本 `V20261126__recover_lost_running_executions.sql`
- [x] 文档：`docs/部署运行文档.md` 第 12 节

## 验证

- [x] 引擎单测 `execute-service/test/status-error-status.test.ts`（3 例通过）
- [x] 平台单测 `ExecutionStatusSyncServiceTest`（2 例通过）
- [x] `mvn -q -pl platform-service -am compile -DskipTests` 通过
- [x] `npx tsc --noEmit` 通过
- [x] SQL 文件无 BOM 校验

## 部署

- [ ] 重新构建 platform-service jar 与 execute-service dist 并部署
- [ ] 部署后执行一次性收敛 SQL（如仍有残留）
