# Tasks: environment-host-mapping

## 后端（platform-service）

- [x] 1. 迁移脚本 `V20261224__add_environment_host_mapping.sql`（`environments.host_mapping`）
- [x] 2. `Environment` 实体新增 `hostMapping`
- [x] 3. `EnvironmentService`：`normalizeHostMapping`（严格校验 + 规范化）、`hostMappingOf`（容错读取）、创建/更新接入（空串清除显式置空）
- [x] 4. `CaseExecutionService.buildExecuteRequest` 派发时快照环境域名映射（不依赖占位符）
- [x] 5. `DebugExecutionService` 调试按请求环境快照域名映射
- [x] 6. `ExecuteRequest` 新增 `hostMapping` 快照字段（NON_NULL）
- [x] 7. `NodeJobPayload` 新增 `extraHosts`（NON_NULL）+ `JobQueueService.buildPayload` 按 seq 合并且先入队者优先（冲突告警）

## node-agent

- [x] 8. `JobPayload` 新增 `extraHosts`；`PlatformClient.poll` 解析数组（兼容缺省）
- [x] 9. `DockerCli.sanitizeExtraHosts` 防御性校验 + `buildRunArgs` 逐条 `--add-host`；`NodeAgent` 过滤告警并传参；`Main.runJob` 传空列表
- [x] 10. 更新/新增单测：`DockerCliTest`、`PlatformClientTest`、`NodeAgentTest`

## 前端

- [x] 11. `types/index.ts` `Environment` 新增 `hostMapping`
- [x] 12. `EnvironmentEditor.vue` 新增"域名解析"页签：表格编辑、本地校验、保存序列化/清除、左侧列表条目数、生效范围提示

## 测试与验证

- [x] 13. 后端单测：`EnvironmentService.normalizeHostMapping` / `hostMappingOf` / 持久化与清除、`JobQueueService` 合并与先入队优先、`CaseExecutionService` 无占位符快照
- [x] 14. 后端 `mvn -q -pl platform-service -am compile -DskipTests` 通过
- [x] 15. node-agent `mvn test` 通过
- [x] 16. 前端改动文件诊断零错误（ReadLints）
- [x] 17. 执行镜像评估：`execute-service` 无运行时改动，无需重建执行镜像；节点需升级 node-agent
- [x] 18. 契约单测：`execute-service/test/job-schema.test.ts`（平台附加的 `hostMapping` / `extraHosts` 字段被 zod 忽略而非拒绝）
