# Proposal: environment-host-mapping

## 为什么改

内网测试时部分被测域名依赖本机 `hosts` 解析。本地执行机（`LOCAL`）可使用用户本机的 `hosts`；平台节点执行时用例跑在 Docker 作业容器内，`USER node` + `--cap-drop ALL` 无法修改容器 `/etc/hosts`，且节点上手工配的 hosts 不会进入容器，导致这类域名在平台节点全部解析失败。

## 改什么

1. 环境配置新增"域名解析"映射（域名 → IPv4），在环境编辑器中以独立页签维护。
2. 平台派发执行请求时，按实际执行环境（显式指定 > 用例绑定环境）解析域名映射并快照进执行请求 / 作业项。
3. 平台节点领取作业时，按用例入队顺序合并映射（同名域名先入队者优先），通过 `NodeJobPayload.extraHosts` 下发给 node-agent。
4. node-agent 校验后逐条转换为 `docker run --add-host 域名:IP`，写入作业容器 `/etc/hosts`。

## 影响范围

- 后端：`platform-service`（Flyway 迁移、`Environment` 实体、`EnvironmentService` 校验/解析、`CaseExecutionService` / `DebugExecutionService` 快照、`ExecuteRequest`、`NodeJobPayload`、`JobQueueService` 载荷组装）。
- 节点代理：`node-agent`（`JobPayload` / `PlatformClient` 解析 `extraHosts`、`DockerCli` 生成 `--add-host`、`NodeAgent` 传参）。
- 前端：`EnvironmentEditor.vue`、`types/index.ts`。
- 执行引擎 `execute-service` **无改动**（`ExecuteRequest.hostMapping` 仅平台内部使用，引擎 zod 忽略未知字段），**无需重建执行镜像**。
- **所有执行节点必须同步升级 node-agent** 到支持 `extraHosts` 的版本（不做版本门禁，旧 agent 静默忽略该字段）。
