# 任务清单

## 1. 后端平台

- [x] 1.1 `EngineImageService` 放宽镜像名校验（完整镜像名即可，不强制标签），自动生成内部版本号
- [x] 1.2 `NodeHeartbeatResponse` 移除 `desiredImage`，`ExecutionNodeService` 不再下发目标镜像
- [x] 1.3 `JobQueueService.claim` 移除本地镜像匹配条件，有空位即可派发
- [x] 1.4 `ExecutionJobStateService` 排队原因只保留"等待可用执行节点 / 等待前序用例"
- [x] 1.5 更新平台单测（EngineImageService / ExecutionNodeService / JobQueueService / ExecutionJobStateService / InternalNodeController / ExecutionDispatcher）

## 2. 执行节点 agent

- [x] 2.1 移除 `Images` 下拉 / 拉取逻辑与 `STP_ENGINE_IMAGE_PREFIX`
- [x] 2.2 `NodeAgent` 心跳直接上报 `docker images`，移除目标镜像拉取线程
- [x] 2.3 `DockerCli.buildRunArgs` 固定追加 `--pull=never`，镜像缺失时 `docker run` 直接失败
- [x] 2.4 更新 agent 单测并通过 `mvn test` / `mvn package`

## 3. 前端与文档

- [x] 3.1 执行节点页简化为单个"执行镜像"输入 + 保存，移除版本号/备注与发布历史列
- [x] 3.2 更新提示文案与执行状态等待原因常量
- [x] 3.3 更新部署使用说明与 node-agent README

## 4. 验证

- [x] 4.1 后端相关单测与编译通过
- [x] 4.2 node-agent 单测与打包通过
- [x] 4.3 前端受影响的执行状态单测与 `vue-tsc --noEmit` 通过
- [x] 4.4 验证资产落盘到 `verification/`
