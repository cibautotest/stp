# 验证证据：项目执行方式优先于个人执行机地址

## 1. 后端单测

- 专项：`mvn -q -pl platform-service -am test -Dtest=ExecutionDispatcherTest`
  - `Tests run: 12, Failures: 0, Errors: 0, Skipped: 0`
- 全量：`mvn -q -pl platform-service -am test`（日志 `logs/verify/execution-mode-priority-tests.log`）
  - `exit=0`，54 个测试类，`tests=441 failures=0 errors=0`

## 2. API 实测（临时实例 18081，新打包 jar）

前置数据：
- `projects`：`测试项目1`（id `2090356366750982146`），`execution_mode = PLATFORM`
- `users`：`sysadmin`，`execute_service_url = http://localhost:3001`

请求：

```
POST http://localhost:18081/api/platform/execute/cases/2090666783431925762
Authorization: Bearer <sysadmin token>
```

响应：

```json
{"caseId":"2090666783431925762","executionId":"60ad87fc92ef45c79427970fa50ca254"}
```

账本与作业（`uitest` 库）：

| 表 | 关键字段 |
|---|---|
| `execution_record` | `execution_id=60ad87fc92ef45c79427970fa50ca254`, `status=PENDING`, `job_id=a5d5ea4f38bb4d658c9b08fd2647b09a`, `execute_service_url=NULL` |
| `execution_jobs` | `id=a5d5ea4f38bb4d658c9b08fd2647b09a`, `trigger_type=SINGLE`, `status=QUEUED`, `engine_version=stp/execute:dev` |

说明：判定为平台节点链路（预生成 32 位 executionId、写 PENDING 账本与 QUEUED 作业），未向 `http://localhost:3001` 提交。实测期间临时停止 `stp-agent` 防止真实领取，验证后已清理该次测试的 `execution_job_items`、`execution_jobs`、`execution_record` 记录并重新启动 `stp-agent`；临时实例已停止。

## 3. 前端

- `ReadLints`：`frontend/src/views/project-settings/index.vue` → No diagnostics found。
- 文案：项目设置页"执行方式"说明改为"项目执行方式优先于个人设置里的执行机地址……"。
