# Proposal: 执行节点 agent 与节点接入

## 背景 (Why)

平台纳管执行节点的控制面约定为"节点只主动连平台，平台不访问节点"。节点上需要一个轻量常驻组件，负责与平台保持联系，并按平台下发的作业拉起、监视、清理引擎容器。节点上除 Docker 外不安装其他依赖，agent 本身也以容器方式运行。

## 变更内容 (What Changes)

- 新增组件 `node-agent/`（Java 11 + Maven，与平台后端同一语言和构建工具）：
  - **常驻模式**（默认）：心跳、长轮询领作业、拉镜像、起停容器、上报作业事件；
  - **一次性模式** `run-job`：按给定作业文件和镜像跑一个引擎容器后退出，用于联调与排障。
- agent 通过 Docker CLI 操作容器（挂载 `/var/run/docker.sock`），作业容器统一带标签 `stp.job.id`，agent 重启后按标签重新认领。
- 作业容器加固（以稳定为目标）：限制内存、CPU 与进程数，`--cap-drop ALL` 加 `no-new-privileges`，只读挂载作业目录，不挂载其他宿主机目录。
- 平台侧新增节点接入的最小闭环：
  - `execution_nodes` 表与节点的增查接口（sysadmin）：创建节点时生成节点凭证，仅返回一次；
  - 内部接口（`X-Node-Token` 校验）：心跳、长轮询领作业、作业事件上报；
  - 本变更中长轮询恒返回"无作业"，真正的派发在 `managed-node-scheduling` 中接入。
- 新增 `node-agent/Dockerfile` 与接入文档：一条 `docker run` 完成节点接入。

不在范围：作业的生成与派发、状态账本、对账、镜像发布、节点管理页面（见 `managed-node-scheduling`）。

## Capabilities

### New Capabilities

- `execution-node-agent`：节点 agent 维持与平台的心跳，按作业拉起、监视、清理引擎容器并上报事件；重启后可重新认领运行中的作业容器。
- `execution-node-registry`：平台以节点凭证识别节点，记录其状态、容量、镜像与运行中的作业；管理员可创建并查看节点。

### Modified Capabilities

无（`openspec/specs/` 当前为空）。

## 影响

- **新增目录**：`node-agent/`（源码、`Dockerfile`、`pom.xml`、JUnit 5 测试）。
- **后端**：`ExecutionNode` 实体、Mapper、`ExecutionNodeService`、`ExecutionNodeController`（管理接口）、`InternalNodeController`（内部接口）、`SecurityConfig` 白名单、迁移 SQL。
- **接口**：新增 3 个节点内部端点（免登录，节点凭证校验）与一组 sysadmin 管理端点。
- **运行环境**：节点需 Docker；当前在 Windows（Docker Desktop）上验证，之后迁入内网红帽 7 x86_64（Docker CE、内网制品库、HTTP 访问平台）。agent 容器需挂载 Docker 套接字与作业根目录；宿主机路径与容器内路径不一致时（Windows）通过环境变量指定宿主机路径。
