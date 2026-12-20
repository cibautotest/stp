# 验证用例清单

| 编号 | 场景 | 步骤 / 输入 | 预期结果 | 对应测试/位置 |
|---|---|---|---|---|
| TC-1 | 保存带标签完整镜像名 | `EngineImageService.publish("registry.example.com/stp/execute-service:1.2.0", null, "首版", 7L)` | 保存成功，当前镜像为该值，历史写入 | `backend/platform-service/src/test/java/com/smarttesting/platform/service/EngineImageServiceTest.java` `publishSwitchesCurrent` |
| TC-2 | 保存不带标签镜像名 | `EngineImageService.publish("registry.example.com/stp/execute-service", null, null, 7L)` | 保存成功，不报必须带标签 | `EngineImageServiceTest` `acceptsImageWithoutTag` |
| TC-3 | 非法镜像名 | 空串、含反引号、结尾 `:` | 抛 `IllegalArgumentException` | `EngineImageServiceTest` `invalidImageRejected` |
| TC-4 | 心跳响应不再下发目标镜像 | `GET/POST` 心跳处理 | `NodeHeartbeatResponse` 仅含 `nodeId` 与 `cancelJobIds` | `ExecutionNodeServiceTest`、`InternalNodeControllerTest` |
| TC-5 | 节点本地无镜像仍派发 | `JobQueueService.claim`，节点 `localImages=[]`，作业 `engineVersion=registry/stp/execute-service:1.0.0` | `markDispatched` 调用且返回载荷，不因镜像缺失卡住 | `JobQueueServiceTest` `nodeWithoutImageStillClaimsJob` |
| TC-6 | 排队原因简化 | 作业 `QUEUED`，无节点/在线节点 | 原因均为"等待可用执行节点" | `ExecutionJobStateServiceTest` `queuedJobShowsQueuePosition` / `queuedJobWaitsForNodeWhenOnline` |
| TC-7 | docker run 禁止自动拉取 | `DockerCli.buildRunArgs(...)` | 参数包含 `--pull never` | `node-agent/src/test/java/com/smarttesting/agent/DockerCliTest.java` `buildRunArgs` |
| TC-8 | 镜像缺失启动失败 | `NodeAgent.accept` 中 `docker.run` 抛 `DockerException("no such image")` | 上报 `START_FAILED`，释放并发位并清理作业目录 | `NodeAgentTest` `reportsStartFailed` |
| TC-9 | 前端等待原因文案 | `waitingReasonText` / 类型检查 | 仅保留节点等待与前序用例两种原因，类型检查零错误 | `frontend/src/utils/executionStatus.test.ts`、`npm run type-check` |
