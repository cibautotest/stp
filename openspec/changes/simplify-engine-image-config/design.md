# 设计说明：简化执行引擎镜像配置

## D1 执行镜像配置

- 管理员在"执行节点"页只填写完整镜像名并保存，前端不再传 `version` / `remark`。
- 后端保留 `version` 列满足既有表约束：未显式传版本时取镜像标签；镜像无标签时取镜像名最后一段；与已有版本冲突时自动追加时间戳后缀。显式传入版本仍按旧规则做唯一性校验。
- 镜像名校验只限制为空、超长或非法字符（空白、控制字符、结尾 `/` 或 `:` 等），不再强制要求存在标签。

## D2 不通知节点拉取镜像

- 心跳响应 `NodeHeartbeatResponse` 移除 `desiredImage`。
- node-agent 移除 `Images` 类及 `pullIfMissing` / `pullDesiredAsync` 逻辑、移除 `STP_ENGINE_IMAGE_PREFIX`。
- 心跳仍上报节点 `docker images` 列表（用于平台展示），但不参与派发判断。

## D3 顺序：缺失镜像在节点执行时报错

- `JobQueueService.claim` 去掉 `localImages.contains(engineVersion)` 条件：在线、未禁用且有并发空位的节点即可领取最早入队的已封口作业。
- `DockerCli.buildRunArgs` 固定传 `--pull=never`，防止 `docker run` 隐式拉取镜像。
- 节点本地缺少镜像时，`docker run` 失败，`NodeAgent.accept` 上报 `START_FAILED`，平台 `ExecutionJobStateService` 将作业置为 `FAILED` 并把错误写入关联记录与报告。
- `ExecutionJobStateService` 排队原因统一为"等待可用执行节点"或"等待前序用例"，移除"等待具备该引擎版本的执行节点"。
