# 验证证据

日期：2026-12-19

## 单元测试

- 后端定向单测：
  - 命令：`cd backend && mvn -q -pl platform-service -am test -Dtest=EngineImageServiceTest,ExecutionNodeServiceTest,ExecutionJobStateServiceTest,JobQueueServiceTest,ExecutionDispatcherTest,InternalNodeControllerTest -DfailIfNoTests=false`
  - 结果：退出码 0
- 后端全量与打包：
  - 命令：`cd backend && mvn -q -pl platform-service -am package`
  - 结果：退出码 0，472 个用例全部通过
  - 同时修复了既有的时间敏感测试 `NlpOptimizeStatsServiceTest.aggregatesStats`（原先用 `now.minusHours(1/2)` 构造"今天"数据，凌晨 00:00~02:00 会跨到前一天）；改为固定使用今天凌晨时刻，与时间无关。该修复此前在全量单测中单独运行复现失败，修复后单跑及全量打包均通过
- node-agent 单测与打包：
  - 命令：`cd node-agent && mvn -q test`、`mvn -q package -DskipTests`
  - 结果：退出码 0
- 前端单测：
  - 命令：`cd frontend && npm test -- --run`
  - 结果：28 个测试文件、293 个用例全部通过

## 编译 / 类型检查

- `cd backend && mvn -q -pl platform-service -am compile -DskipTests`：退出码 0
- `cd frontend && npm run type-check`（`vue-tsc --noEmit`）：退出码 0

## 关键行为代码证据

- `backend/platform-service/src/main/java/com/smarttesting/platform/service/EngineImageService.java`：`publish` 仅要求完整镜像名，`defaultVersion` 兼容无标签镜像
- `backend/platform-service/src/main/java/com/smarttesting/platform/service/JobQueueService.java`：`claim` 不再读取/匹配 `localImages`
- `backend/platform-service/src/main/java/com/smarttesting/platform/model/node/NodeHeartbeatResponse.java`：已移除 `desiredImage`
- `node-agent/src/main/java/com/smarttesting/agent/DockerCli.java`：`buildRunArgs` 固定加入 `--pull never`
- `node-agent/src/main/java/com/smarttesting/agent/NodeAgent.java`：已移除镜像拉取线程，仅心跳上报 `docker images`
- `frontend/src/views/nodes/index.vue`：镜像配置收敛为单个"执行镜像"输入 + 保存

## 未做项

- 未重启本机正在运行的 8081 平台进程 / 执行节点 agent，未做实时页面点击与真实缺镜像容器失败链路端到端验证；需部署新 platform-service jar、前端 dist 与 node-agent 后验证。