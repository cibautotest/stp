# 验证证据：本地执行机不可达时自动回退平台节点

## 1. 后端编译与打包

命令：`cd backend && mvn -q -pl platform-service -am package -DskipTests`
结果：退出码 0，生成 `platform-service/target/platform-service-1.0.0-SNAPSHOT.jar`（97,505,570 bytes，2026-12-21 14:00）。

## 2. 后端全量单测

- 首次全量（`logs/verify/local-executor-fallback-tests.log`）：492 条中 1 条错误 `ParameterizationControllerTest$Stream.sseAndEnvError`（Mockito `UnnecessaryStubbing`，SSE 异步线程时序），与本次改动无关；单跑该用例通过。
- 复跑全量（`logs/verify/local-executor-fallback-tests-rerun.log`）：`MVN_TEST_EXIT=0`；`target/surefire-reports/TEST-*.xml` 汇总：**63 个测试类，492 条用例，failures=0，errors=0，skipped=0**。
- 本次新增/修改用例全部通过：`ExecutionDispatcherTest`（20 条）、`JobQueueServiceTest`（含新增 `promotesLocalBatchPlaceholder`）。

## 3. API 实测（临时实例 18081）

启动：新打包 jar + 本地 MySQL，`--server.port=18081`，日志 `logs/verify/local-fallback-platform.log`。
临时数据状态（本地开发库，验证后已恢复）：

- `users.id=1`：`execute_service_url=http://127.0.0.1:39999`（不可达端口）
- `projects.id=2090356366750982146`：`execution_mode=LOCAL`

请求：

```
POST http://localhost:18081/api/platform/execute/cases/2090666783431925762
Cookie: token=<sysadmin>
Content-Type: application/json
{}
```

响应：

```json
{"caseId":"2090666783431925762","executionId":"c50b230ae6424cc78bdfdd643a04719a","reportId":491}
```

平台日志：

```
WARN  ExecutionDispatcher - [Dispatch] 本地执行机不可用，自动切换平台节点执行: caseId=2090666783431925762, url=http://127.0.0.1:39999, reason=I/O error on POST request for "http://127.0.0.1:39999/execute/async": Connection refused: connect; nested exception is java.net.ConnectException: Connection refused: connect
INFO  ExecutionDispatcher - [Dispatch] 已入平台作业队列: caseId=2090666783431925762, executionId=c50b230ae6424cc78bdfdd643a04719a, jobId=7c611b4510984738a1e5915fd670bef7
```

数据库核对：

| 表 | 关键字段 |
|---|---|
| `execution_record` | `execution_id=c50b230ae6424cc78bdfdd643a04719a`, `job_id=7c611b4510984738a1e5915fd670bef7`, `execute_service_url=NULL` |
| `execution_jobs` | `id=7c611b4510984738a1e5915fd670bef7`, `trigger_type=SINGLE`, `engine_version=stp/execute:20261220`, `sealed=1`, `item_count=1`, `max_runtime_sec=1200`，随后被本地节点（nodeId `2133441626670862338`）领取并执行至 `SUCCESS` |
| `execution_job_items` | `job_id=7c6...`, `execution_id=c50...`, `seq=1` |

说明：用例自身执行失败（`page.goto: ERR_BLOCKED_BY_CLIENT`，本地节点仍为未含 Chrome HTTPS 降级参数的旧执行镜像），与本次回退派发链路无关；回退后的入队、节点领取、结果回调链路均已跑通。

## 4. 清理与恢复

- 恢复 `users.id=1.execute_service_url=http://localhost:3001`
- 恢复 `projects.id=2090356366750982146`：`execution_mode=PLATFORM`、`execute_service_url=http://localhost:3001`
- 恢复 `test_cases.id=2090666783431925762`：`status=SUCCESS`、`last_report_id=490`、`executed_at=2026-12-21 13:50:34`、`report_generated_at=2026-12-21 13:50:34`
- 删除：`reports.id=491`、`report_step(report_id=491)` 7 条、`execution_record(execution_id=c50...)`、`execution_job_items(job_id=7c6...)`、`execution_jobs(id=7c6...)`
- 停止临时实例 18081（端口已确认不再监听）
