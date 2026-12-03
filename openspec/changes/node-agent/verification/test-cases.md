# 验收用例：node-agent

> 单测代码位置：后端 `platform-service/src/test/java/com/smarttesting/platform/`（`ExecutionNodeServiceTest`、`InternalNodeControllerTest`）；agent `node-agent/tests/`（`docker-args.test.ts`、`agent-state.test.ts`、`platform-client.test.ts`）。

## 单元测试（red-green）

| 编号 | 用例 | 预期 | 覆盖点 |
|---|---|---|---|
| U1 | `docker run` 参数构造 | 含标签、内存 / CPU / 进程数限制、`--cap-drop ALL`、`no-new-privileges`、只读挂载作业目录、逐项 `-e`；参数为数组不经 shell | agent `docker.ts` |
| U2 | 作业 ID 含路径分隔符或非法字符 | 拒绝并上报 `START_FAILED` | agent `job-store.ts` |
| U3 | 状态机：领到作业 → 预占并发位 → 启动成功 / 启动失败 | 上报 `STARTED` / `START_FAILED`，失败释放并发位 | agent `agent.ts` |
| U4 | 容器退出 | 采集退出码与日志尾部，上报 `EXITED`，清理容器与作业目录 | agent `agent.ts` |
| U5 | 心跳 `cancelJobIds` / 超过 `maxRuntimeSec` | 上报带 `cancelled` / `timedOut` 的 `EXITED` | agent `agent.ts` |
| U6 | 重启认领：运行中容器被纳入监视，已退出的被清理 | 心跳列表包含运行中作业 | agent `agent.ts` |
| U7 | 镜像列表过滤与拉取互斥 | 只上报引擎镜像，同一时间只拉一个 | agent `images.ts` |
| U8 | 平台客户端：请求头带 `X-Node-Token`，长轮询非 2xx 退避 | 请求体与请求头符合契约 | agent `platform-client.ts` |
| U9 | 心跳登记与凭证校验 | 有效凭证登记成功，无效返回 401 | 后端 `InternalNodeController` |
| U10 | 心跳超时置离线 | 超过 60 秒无心跳的节点变为离线 | 后端 `ExecutionNodeService` |

## 接口与端到端验收

| 编号 | 步骤 | 预期 |
|---|---|---|
| A1 | sysadmin 创建节点 | 返回节点凭证（仅此一次），列表中出现该节点且状态为离线 |
| A2 | 普通用户创建节点 | 被拒绝 |
| A3 | 按接入命令启动 agent | 60 秒内节点变为在线，容量、本地镜像显示正确 |
| A4 | 停止 agent | 60 秒后节点变为离线 |
| A5 | 禁用节点后观察其长轮询 | 返回 204，心跳仍被接受 |
| A6 | `run-job` 跑一个作业 | 容器运行至结束，终端打印退出码，平台日志出现 `EXITED` 事件 |
| A7 | 作业运行中重启 agent | 心跳仍上报该作业，容器退出后事件正常上报，容器与作业目录被清理 |
| A8 | 检查运行中的作业容器（`docker inspect`） | 标签、资源限制、能力丢弃、只读挂载与设计一致，未挂载其他宿主机目录 |
