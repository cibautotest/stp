# 验证证据

## 1. 引擎单测（Vitest）

```
$ cd execute-service; npx vitest run test/status-error-status.test.ts
 ✓ test/status-error-status.test.ts (3 tests) 7ms
 Test Files  1 passed (1)
      Tests  3 passed (3)
 exit=0
```

## 2. 平台单测（JUnit 5 + Mockito）

```
$ cd backend; mvn -pl platform-service -am test -Dtest=ExecutionStatusSyncServiceTest -DfailIfNoTests=false
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
 test-exit=0
```

（日志中一条 `[ExecutionStatusSync] Failed to sync executionId: exec-404` 来自 P2 的 5xx 场景，属期望行为）

## 3. 编译

```
$ mvn -q -pl platform-service -am compile -DskipTests
 compile-exit=0

$ cd execute-service; npx tsc --noEmit
 tsc-exit=0
```

## 4. SQL 文件编码

```
$ first3=45,45,32 ; hasBOM=False
```

## 5. 历史问题日志（修复对象）

本地历史运行日志 `logs/verify-platform-18082.log` 复现了同样形态：

```
2026-11-25 09:24:16 ERROR [scheduling-1] c.s.p.s.ExecutionStatusSyncService
  - [ExecutionStatusSync] Failed to sync executionId: face2217-...
org.springframework.web.client.ResourceAccessException: I/O error on GET request for
  "http://localhost:3001/execute/face2217-.../status"
```

内网表现为执行机返回 404 `{"error":"NOT_FOUND","message":"执行记录不存在: <uuid>"}`，
旧逻辑只记录 ERROR、不收敛状态，导致每 10 秒重复。

## 6. 未验证项

- 内网真实环境的端到端验证（V1~V3）需在部署后执行，本次未在 10.3.71.229 上实测；
- 报告中心失败报告的落库结果依赖 `reports` 表 `execution_id` 迁移已执行（`V20261125__add_reports_execution_id.sql`）。
