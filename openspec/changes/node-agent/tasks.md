# 任务清单：node-agent

> 进度追踪唯一事实源：实施过程中实时勾选 [x]

## 0. 环境预检

当前验证环境为 Windows（Docker Desktop）；红帽 7 相关检查在迁入内网前执行，不阻塞本地开发。

- [x] 0.1 Windows：Docker Desktop 下 `docker build` 出 agent 镜像与引擎镜像；用设计的作业容器参数（含 `--shm-size`、挂载 `z` 标签、`--cap-drop ALL`、`no-new-privileges`）启动容器不报错，本地构建的镜像不需要拉取即可被 agent 上报
- [x] 0.2 Windows：按 design D10 的 Windows 接入命令以容器方式启动 agent，节点在 60 秒内变为在线；另在宿主机直接运行 `java -jar node-agent.jar` 接入一次，同样在线
- [x] 0.3 Windows：领到一个作业，agent 写入的作业文件能被作业容器读到（宿主机路径转换正确），作业容器能通过 `host.docker.internal` 访问平台并完成结果回调（本变更平台不下发作业，用 `run-job` 模式验证了同一条写入与挂载路径）
- [ ] 0.4 迁入前（红帽 7）：确认 Docker CE 版本与存储驱动，记录 agent 镜像内的命令行版本与节点守护进程版本兼容；用 agent 镜像启动容器执行 `java -version`；红帽 7 内核为 3.10，该镜像在内网能否运行没有官方保证，不能运行则先停下并向用户报告，再决定是否更换基础镜像
- [ ] 0.5 迁入前（红帽 7）：用引擎镜像在该节点上启动 Chrome（`google-chrome --version` 与一个最小 Playwright 脚本）；失败同样先停下报告
- [ ] 0.6 迁入前（红帽 7）：确认 SELinux 状态（`getenforce`）与 firewalld 状态；强制模式下作业目录挂载带 `z` 标签后容器内可读、agent 能连接 Docker 套接字；作业容器能访问平台，不通则在接入说明中写明需要放行的规则
- [ ] 0.7 迁入前（内网制品库）：agent 镜像的基础镜像（`eclipse-temurin:11-jre`、`maven:3.8-eclipse-temurin-11`、`docker:27-cli`）和引擎镜像都能从制品库拉取；制品库需要登录时，节点上 `docker login` 后 agent 能拉取成功

## 1. 平台：节点登记

- [x] 1.1 新增迁移 `V20261214.1__add_execution_nodes.sql`（`execution_nodes` 表：名称、凭证、并发容量、标签、状态、容量信息、本地镜像、最近心跳时间），确认无 BOM 并在本地库执行成功（平台启动时由 Flyway 自动执行；版本号需大于当前最大版本 `20261213`，因此没有采用原计划的 `V20261128`）
- [x] 1.2 `ExecutionNode` 实体、Mapper、`ExecutionNodeService`（创建并生成凭证、心跳登记、超时置离线），`cd backend; mvn -q -pl platform-service -am compile -DskipTests` 退出码 0
- [x] 1.3 `ExecutionNodeController`：`POST /api/platform/nodes`（sysadmin，凭证仅返回一次）、`GET /api/platform/nodes`（不返回凭证）、启用 / 禁用；API 实测普通用户创建被拒绝
- [x] 1.4 `InternalNodeController`：`POST /internal/nodes/heartbeat`、`POST /internal/nodes/poll`（`DeferredResult`，25 秒后 204，本变更恒无作业）、`POST /internal/nodes/jobs/{jobId}/events`；请求头 `X-Node-Token` 校验，错误返回 401；`SecurityConfig` 加白名单；单测覆盖 401 与心跳登记（节点被禁用时长轮询立即返回 204，不再等满 25 秒）
- [x] 1.5 心跳超时置离线：定时任务把超过 60 秒无心跳的节点置为离线；单测覆盖

## 2. agent：实现

- [x] 2.1 新建 `node-agent/`（Java 11、独立 `pom.xml`、导入 Spring Boot BOM、maven-shade-plugin 打可执行 jar，包名 `com.smarttesting.agent`）；`cd node-agent; mvn -q package` 退出码 0，产出 `target/node-agent.jar`
- [x] 2.2 平台客户端：基于 `java.net.http.HttpClient` 的心跳、长轮询（非 2xx 按无作业处理并退避）、事件上报三个调用；JUnit 5 用 JDK 自带的 `HttpServer` 起本地假服务，覆盖三者的请求体与请求头
- [x] 2.3 作业 ID 校验与作业目录写入（0644：仅 agent 可写、引擎容器可读，原子写）；新增 `STP_JOBS_HOST_DIR`（传给 Docker 的宿主机路径，默认与作业目录相同）；JUnit 5 覆盖非法 ID 被拒绝，以及设置了 `STP_JOBS_HOST_DIR` 时挂载源使用该路径、未设置时使用默认值
- [x] 2.4 Docker 命令封装：`ProcessBuilder` 调用 `docker run` 参数列表（标签、内存 / CPU / 进程数限制、`--cap-drop ALL`、`no-new-privileges`、`--shm-size`、带 `z` 标签的只读挂载作业目录、逐项 `-e`）、`inspect` / `logs` / `stop` / `rm` / `pull` / `ps`；JUnit 5 断言参数列表内容，且不经过 shell
- [x] 2.5 三个并发循环：心跳、长轮询（仅有空位时发起，`docker run` 成功前预占并发位）、监视（每 5 秒检查，退出后采集退出码与日志尾部 → 上报 `EXITED` → 清理）；JUnit 5 覆盖状态机转换（注入假的 Docker 封装）
- [x] 2.6 启动失败上报 `START_FAILED`；心跳 `cancelJobIds` → `docker stop` → 上报 `cancelled`；超过 `maxRuntimeSec` → 上报 `timedOut`；JUnit 5 覆盖三种情况
- [x] 2.7 重启认领：启动时按标签 `stp.job.id` 列出运行中容器并纳入监视，清理带标签的已退出容器；JUnit 5 覆盖
- [x] 2.8 镜像拉取：`desiredImage` 不在本地时拉取，同一时间只拉一个；镜像名为含制品库地址的完整名称，agent 不拼接仓库地址；JUnit 5 覆盖
- [x] 2.9 `run-job` 一次性模式：`java -jar node-agent.jar run-job --job-file <路径> --image <镜像>` 跑完后打印退出码与日志尾部

## 3. 镜像与验证

- [x] 3.1 新增 `node-agent/Dockerfile`（多阶段：Maven 构建 jar → `eclipse-temurin:11-jre` 运行，并从 `docker:cli` 拷贝 `docker` 二进制）与接入说明 `node-agent/README.md`（Windows 与 Linux 两种接入命令；红帽 7 的 SELinux、firewalld、制品库登录作为迁入内网前的检查项）；基础镜像地址做成构建参数；`docker build` 成功
- [x] 3.2 接入实测：平台创建节点 → 按接入命令启动 agent → 节点列表显示在线、容量与本地镜像正确；停止 agent 后 60 秒内变为离线
- [x] 3.3 事件实测：`run-job` 模式不向平台上报事件，改为常驻模式实测：先启动一个带作业标签的运行中容器，再启动 agent，容器退出后平台收到对应的 `EXITED` 事件（200）；带非法作业 ID 的载荷被 agent 拒绝并上报 `START_FAILED` 由单测覆盖（本变更平台不下发作业，无法端到端触发）
- [x] 3.4 重启实测：作业运行中启动 agent，心跳的运行中作业列表包含该作业，容器退出后事件正常上报，容器与作业目录被清理
- [x] 3.5 按 `verification/test-cases.md` 跑完全部验收用例，编译与测试退出码、实测现象写入 `verification/evidence.md`，结论写入 `verification/report.md`
