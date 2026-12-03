# 任务清单：node-agent

> 进度追踪唯一事实源：实施过程中实时勾选 [x]

## 1. 平台：节点登记

- [ ] 1.1 新增迁移 `V20261128__add_execution_nodes.sql`（`execution_nodes` 表：名称、凭证、并发容量、标签、状态、容量信息、本地镜像、最近心跳时间），确认无 BOM 并在本地库执行成功
- [ ] 1.2 `ExecutionNode` 实体、Mapper、`ExecutionNodeService`（创建并生成凭证、心跳登记、超时置离线），`cd backend; mvn -q -pl platform-service -am compile -DskipTests` 退出码 0
- [ ] 1.3 `ExecutionNodeController`：`POST /api/platform/nodes`（sysadmin，凭证仅返回一次）、`GET /api/platform/nodes`（不返回凭证）、启用 / 禁用；API 实测普通用户创建被拒绝
- [ ] 1.4 `InternalNodeController`：`POST /internal/nodes/heartbeat`、`POST /internal/nodes/poll`（`DeferredResult`，25 秒后 204，本变更恒无作业）、`POST /internal/nodes/jobs/{jobId}/events`；请求头 `X-Node-Token` 校验，错误返回 401；`SecurityConfig` 加白名单；单测覆盖 401 与心跳登记
- [ ] 1.5 心跳超时置离线：定时任务把超过 60 秒无心跳的节点置为离线；单测覆盖

## 2. agent：实现

- [ ] 2.1 新建 `node-agent/`（Node 20 + TypeScript + ESM + Vitest，`package.json` 含 `build` / `test` / `start`）；`npx tsc` 与 `npx vitest run` 通过
- [ ] 2.2 平台客户端：心跳、长轮询（非 2xx 按无作业处理并退避）、事件上报三个调用；Vitest 用本地假服务覆盖三者的请求体与请求头
- [ ] 2.3 作业 ID 校验与作业目录写入（0600、原子写）；Vitest 覆盖非法 ID 被拒绝
- [ ] 2.4 Docker 命令封装：`docker run` 参数数组（标签、内存 / CPU / 进程数限制、`--cap-drop ALL`、`no-new-privileges`、只读挂载作业目录、逐项 `-e`）、`inspect` / `logs` / `stop` / `rm` / `pull` / `ps`；Vitest 断言参数数组内容，且不经过 shell
- [ ] 2.5 三个并发循环：心跳、长轮询（仅有空位时发起，`docker run` 成功前预占并发位）、监视（每 5 秒检查，退出后采集退出码与日志尾部 → 上报 `EXITED` → 清理）；Vitest 覆盖状态机转换（注入假的 Docker 封装）
- [ ] 2.6 启动失败上报 `START_FAILED`；心跳 `cancelJobIds` → `docker stop` → 上报 `cancelled`；超过 `maxRuntimeSec` → 上报 `timedOut`；Vitest 覆盖三种情况
- [ ] 2.7 重启认领：启动时按标签 `stp.job.id` 列出运行中容器并纳入监视，清理带标签的已退出容器；Vitest 覆盖
- [ ] 2.8 镜像拉取：`desiredImage` 不在本地时拉取，同一时间只拉一个；Vitest 覆盖
- [ ] 2.9 `run-job` 一次性模式：`node dist/index.js run-job --job-file <路径> --image <镜像>` 跑完后打印退出码与日志尾部

## 3. 镜像与验证

- [ ] 3.1 新增 `node-agent/Dockerfile`（`node:20-bookworm-slim` + 从 `docker:cli` 拷贝 `docker` 二进制）与接入说明；`docker build` 成功
- [ ] 3.2 接入实测：平台创建节点 → 按接入命令启动 agent → 节点列表显示在线、容量与本地镜像正确；停止 agent 后 60 秒内变为离线
- [ ] 3.3 事件实测：用 `run-job` 跑一个作业，平台日志中出现对应的 `EXITED` 事件；带非法作业 ID 的载荷被 agent 拒绝并上报 `START_FAILED`
- [ ] 3.4 重启实测：作业运行中重启 agent，心跳的运行中作业列表仍包含该作业，容器退出后事件正常上报
- [ ] 3.5 按 `verification/test-cases.md` 跑完全部验收用例，编译与测试退出码、实测现象写入 `verification/evidence.md`，结论写入 `verification/report.md`
