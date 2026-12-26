# Evidence: environment-host-mapping

## 1. 后端编译

命令：`mvn -q -pl platform-service -am compile -DskipTests`（JAVA_HOME=`C:\Program Files\Java\jdk-11.0.32`）

结果：`EXIT=0`（无编译错误）

## 2. 后端单测

命令：`mvn -q -pl platform-service test -Dtest=EnvironmentServiceTest,JobQueueServiceTest,CaseExecutionParameterTest,ExecutionDispatcherTest,InternalNodeControllerTest`

结果：`EXIT=0`，surefire 汇总：

- `EnvironmentServiceTest`：Tests run: 21, Failures: 0, Errors: 0, Skipped: 0
- `JobQueueServiceTest`：Tests run: 13, Failures: 0, Errors: 0, Skipped: 0
- `CaseExecutionParameterTest`：Tests run: 14, Failures: 0, Errors: 0, Skipped: 0
- `InternalNodeControllerTest`：Tests run: 8, Failures: 0, Errors: 0, Skipped: 0

日志片段（合并冲突告警已按预期输出）：

```
WARN com.smarttesting.platform.service.JobQueueService - [JobQueue] 作业 j1 域名解析冲突：test.example.com 已映射到 10.1.2.3（先入队用例），忽略后入队用例的 10.9.9.9
```

## 3. node-agent 测试

命令：`cd node-agent && mvn -q test`（JAVA_HOME=`C:\Program Files\Java\jdk-11.0.32`）

结果：`EXIT=0`，surefire 汇总：

- `DockerCliTest`：Tests run: 8, Failures: 0, Errors: 0, Skipped: 0
- `JobStoreTest`：Tests run: 4, Failures: 0, Errors: 0, Skipped: 0
- `NodeAgentTest`：Tests run: 12, Failures: 0, Errors: 0, Skipped: 0
- `PlatformClientTest`：Tests run: 4, Failures: 0, Errors: 0, Skipped: 0

日志片段（非法 extraHosts 过滤告警已按预期输出）：

```
WARN c.s.agent.NodeAgent - 作业 extraHosts 含非法条目已忽略: jobId=job-1, total=3, valid=1
```

## 4. 执行引擎契约单测

命令：`cd execute-service && npx vitest run test/job-schema.test.ts`

结果：`Test Files 1 passed (1) / Tests 7 passed (7)`

说明：`execute-service` 仅新增测试文件，`src/**` 无改动。

## 5. 前端诊断

工具：ReadLints（`frontend/src/components/env/EnvironmentEditor.vue`、`frontend/src/types/index.ts`）

结果：`No diagnostics found.`
