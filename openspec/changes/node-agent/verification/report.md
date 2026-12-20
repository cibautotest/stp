# 验收结论：node-agent

> 记录时间：2026-12-14。环境：Windows 本机，Docker Desktop，本地平台 `localhost:8081`。详细现象见 `evidence.md`。

## 结论

Windows 环境下能验证的验收用例全部通过：平台可以登记节点、校验凭证、接收心跳并把超时的节点置为离线；agent 可以用容器方式或宿主机方式接入，能运行作业容器、在重启后重新认领运行中的作业并上报事件。

有三类用例没有完成，原因和后续安排如下：

| 未完成的用例 | 原因 | 后续 |
|---|---|---|
| A11、A12（红帽 7 节点、内网制品库） | 当前只有 Windows 环境，没有红帽 7 节点和制品库 | 迁入内网时按 `node-agent/README.md` 第 4 节逐项检查；任何一项不通过先停下反馈 |
| A7 中"平台派发的作业运行中重启 agent" | 本变更中平台不下发作业 | 用手工构造的运行中容器验证了认领与事件上报；`managed-node-scheduling` 上线后复测 |
| A10 中宿主机方式领作业、上报事件 | 同上 | 认领与事件上报已在宿主机方式验证；领作业由单测覆盖 |

因此本变更暂时不归档，等上面几项补测后再归档。

## 逐项结果

| 编号 | 用例 | 结果 | 依据 |
|---|---|---|---|
| U1 | `docker run` 参数构造 | 通过 | agent `DockerCliTest` |
| U2 | 作业 ID 含非法字符被拒绝 | 通过 | agent `JobStoreTest` |
| U3 | 领到作业后的状态转换 | 通过 | agent `NodeAgentTest` |
| U4 | 容器退出后上报 `EXITED` 并清理 | 通过 | agent `NodeAgentTest`；另见 A6 |
| U5 | 取消与超时 | 通过 | agent `NodeAgentTest` |
| U6 | 重启认领 | 通过 | agent `NodeAgentTest`；另见 A7 |
| U7 | 镜像列表过滤与拉取互斥 | 通过 | agent `ImagesTest` |
| U8 | 平台客户端的请求头与退避 | 通过 | agent `PlatformClientTest` |
| U9 | 心跳登记与凭证校验 | 通过 | 后端 `InternalNodeControllerTest` |
| U10 | 心跳超时置离线 | 通过 | 后端 `ExecutionNodeServiceTest` |
| A1 | 创建节点，凭证仅返回一次 | 通过 | 接口实测 |
| A2 | 普通用户创建节点被拒绝 | 通过 | 接口实测，403 |
| A3 | 启动 agent 后 60 秒内在线 | 通过 | 容器方式与宿主机方式各一次 |
| A4 | 停止 agent 后 60 秒内离线 | 通过 | 接口实测 |
| A5 | 禁用节点后长轮询返回 204，心跳仍被接受 | 通过 | 接口实测：禁用后长轮询 17–53 毫秒内返回 204，心跳 200 |
| A6 | 作业容器退出后平台收到 `EXITED` 事件 | 通过 | `evidence.md` 第 3.4 节 |
| A7 | 重启认领 | 通过（构造场景） | `evidence.md` 第 3.4 节 |
| A8 | 作业容器的参数与设计一致 | 通过 | `docker inspect` 结果见 `evidence.md` 第 3.3 节 |
| A9 | Windows 容器方式接入并执行作业 | 通过 | `evidence.md` 第 3.2、3.3 节 |
| A10 | Windows 宿主机方式接入 | 通过（不含领作业） | `evidence.md` 第 3.1、3.4 节 |
| A11 | 红帽 7 节点接入 | 未验证 | 需要内网环境 |
| A12 | 从需要登录的制品库拉取引擎镜像 | 未验证 | 需要内网环境 |
| A13 | 含 Chrome 页面操作的作业 | 通过 | `run-job` 运行的用例打开了被测页面，共享内存为 1GB |

## 单元测试与构建

| 命令 | 结果 |
|---|---|
| 平台后端 `mvn compile` | 退出码 0 |
| 平台后端 `mvn test` | 退出码 0，14 条通过 |
| agent `mvn package` | 退出码 0 |
| agent `mvn test` | 23 条通过 |
| `docker build`（agent 镜像、引擎镜像） | 均成功 |
