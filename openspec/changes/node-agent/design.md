# Design: 执行节点 agent 与节点接入

## Context

动机见 `proposal.md`。与设计相关的现状与约定：

- 控制面约定：节点只主动连平台。平台到引擎现有的 4 个调用（提交、查状态、取消、合并）在平台节点链路上都不再使用。
- 平台内部接口的现有写法：`SecurityConfig` 逐条 `permitAll`，凭证在 Controller 内手工比对请求头（`X-Report-Upload-Token`），不是拦截器。
- 引擎作业模式的输入是一份 `job.json`（见 `engine-job-mode`），所需的环境变量由外部注入。
- 仓库的 Java 约定：平台后端为 Java 11、Maven、JUnit 5 + Mockito，依赖版本由 Spring Boot BOM（2.7.18）管理；agent 沿用同一套。
- 节点环境分两个阶段：**当前在 Windows（Docker Desktop）上完成基本功能验证**，验证通过后再迁入内网（红帽 7 x86_64、Docker CE、内网制品库、HTTP 访问平台）。agent 的默认接入方式必须在两处都能工作：Windows 特有的差异只用环境变量和挂载参数体现，不维护两套代码；红帽 7 特有的问题在迁入前预检（见 Risks 与 tasks 第 0 节）。据此，本文不涉及 Podman 适配、HTTPS 证书导入和完全离线导入。

## Goals / Non-Goals

**Goals:**

- 节点上除 Docker 外不安装任何东西；agent 的接入是一条 `docker run`。
- agent 与平台之间的全部交互只有三个内部接口，契约在本设计里定死，供 `managed-node-scheduling` 直接实现派发。

**Non-Goals:**

- 作业的生成、派发规则、账本（`managed-node-scheduling`）。
- agent 的高可用：一个节点一个 agent。

## Decisions

### D1 技术栈与位置：Java 11 + Maven，顶层新目录 `node-agent/`

agent 用 Java 11 实现，与平台后端使用同一语言、构建工具（Maven）和测试框架（JUnit 5 + Mockito）。agent 与执行引擎之间没有共享代码（两者的接口只有作业文件和 Docker 命令行），因此不需要与引擎同语言。作为独立组件放在仓库顶层，与 `execute-service/` 平级，不塞进引擎目录，也不加入 `backend/` 的 Maven 父工程（发布节奏不同）。

工程约定：

- 独立的 `node-agent/pom.xml`，Java 11，依赖版本通过导入 Spring Boot BOM（2.7.18）管理，与平台后端一致。
- 依赖保持最少：JSON 用 Jackson，日志用 SLF4J + Logback，HTTP 用 JDK 自带的 `java.net.http.HttpClient`，不引入 Spring。
- 用 maven-shade-plugin 打成可执行 jar（`target/node-agent.jar`），运行方式为 `java -jar node-agent.jar`。
- 包名 `com.smarttesting.agent`。

备选：Node + TypeScript（与引擎同栈）—— 已由用户决定改用 Java；Go 单二进制 —— 部署更轻，但仓库中没有 Go 工程。

### D2 用 Docker CLI 而不是 Docker SDK

agent 通过 `ProcessBuilder` 调用 `docker run / inspect / logs / stop / rm / pull / ps`。理由：出问题时可以照着日志里的命令手工复现，行为对运维透明；不需要引入 Docker 的 Java 客户端依赖。所有命令以参数列表形式传递，不经 shell，作业 ID 先做字符校验。

### D3 agent 与平台之间的契约

```
请求头（三类接口都带）：X-Node-Token: <节点凭证>

POST /api/platform/internal/nodes/heartbeat        每 10s
  请求 { name, agentVersion, dockerVersion,
         capacity { maxConcurrent, cpuCores, memoryMb },
         labels {}, runningJobIds [], images [] }
  响应 { nodeId, desiredImage, cancelJobIds [] }

POST /api/platform/internal/nodes/poll             长轮询，≤25s，仅有空位时发起
  响应 204（无作业）或 200：
  { jobId, image, maxRuntimeSec,
    env { PLATFORM_BASE_URL, PLATFORM_REPORT_UPLOAD_URL, PLATFORM_REPORT_PUBLIC_BASE_URL,
          PLATFORM_CALLBACK_URL, REPORT_UPLOAD_TOKEN, MIDSCENE_MODEL_*, CHROMIUM_SANDBOX, TZ, … },
    jobFile { jobId, items [], merge } }

POST /api/platform/internal/nodes/jobs/{jobId}/events
  请求 { type: STARTED | EXITED | START_FAILED,
         exitCode?, startedAt?, finishedAt?, cancelled?, timedOut?, error?, logsTail? }
```

- `desiredImage` 为 null 表示平台尚未发布镜像，agent 不拉取。
- `cancelJobIds` 搭在心跳响应上，避免再加一个通道。
- `env` 里的平台地址（`PLATFORM_BASE_URL` 等）由平台下发，并且必须是**作业容器内**可达的地址：容器里的 `localhost` 指向容器自己，Windows 的 Docker Desktop 上要用 `host.docker.internal`，Linux 上要用宿主机 IP。agent 原样透传，不改写；地址的来源在 `managed-node-scheduling` 中确定。
- 本变更中平台对 `poll` 恒返回 204；`events` 只记日志。派发与账本在 `managed-node-scheduling` 中实现，契约不变。

### D4 作业容器的运行参数

```
docker run -d
  --name stp-job-<jobId>
  --label stp.job.id=<jobId>
  --memory <STP_MEMORY_LIMIT, 默认 2g>  --cpus <STP_CPU_LIMIT, 默认 2>  --pids-limit 512
  --cap-drop ALL  --security-opt no-new-privileges
  --network bridge（默认）
  --shm-size <STP_SHM_SIZE, 默认 1g>
  -v <作业目录>:/stp/job:ro,z
  -e <载荷 env 的每一项>  -e CHROMIUM_SANDBOX=false
  <image> npm run job
```

不加 `--rm`：agent 需要在容器退出后读取退出码与日志，读完再 `docker rm`。不挂载 Docker 套接字、宿主机根目录或任何其他路径到作业容器。

- `--shm-size`：容器默认的共享内存只有 64MB，Chrome 在页面较重时会崩溃，调到 1g（Playwright 官方建议）。
- 挂载后的 `,z`：给作业目录打 SELinux 标签，否则红帽默认的强制模式下容器读不到 `job.json`；未启用 SELinux 的主机上 Docker 会忽略它，本地开发不受影响。

### D5 agent 内部状态机

```
            ┌──────────────── 长轮询（有空位时）────────────────┐
            │                                                    │
  空闲 ─────┘                                               领到作业
                                                        │
                                            写 job.json（0644，原子写；引擎容器以非 root 运行，需可读）
                                                        │
                                              docker run ──失败──▶ START_FAILED ─▶ 清理
                                                        │
                                                   STARTED
                                                        │
                              每 5s docker inspect ──── ┤ ─── 心跳 cancelJobIds ──┐
                                                        │                    超时 ──┤
                                                    容器退出 ◀────────────────────┘
                                                        │
                                         docker logs --tail 200 → EXITED
                                                        │
                                              docker rm + 删除作业目录
```

- 并发位在 `docker run` 成功前就被预占，防止多个轮询同时启动超额容器。
- 三个循环（心跳、长轮询、监视）并发运行；长轮询循环在预占并发位后暂停发起新的轮询。

### D6 重启后的重新认领

启动时 `docker ps --filter label=stp.job.id --format '{{.Label "stp.job.id"}}'` 得到运行中的作业 ID，纳入监视列表并出现在心跳的 `runningJobIds` 中。平台据此判断作业仍在；平台不再追踪的作业会出现在 `cancelJobIds`，agent 停止并清理。

### D7 镜像拉取

心跳返回的 `desiredImage` 不在 `docker images` 里时触发拉取，同一时刻只拉一个；拉取期间该作业不会被领取，因为平台的派发以心跳上报的 `images` 为准。镜像列表只上报仓库前缀匹配引擎镜像的条目，避免把节点上的无关镜像报给平台。

`desiredImage` 是完整镜像名（如 `<制品库地址>/stp/execute:<版本>`），由平台在发布镜像版本时填写，agent 不拼接仓库地址，也不关心制品库的类型。本地验证时镜像直接构建在本机，不出现在拉取流程里。制品库需要登录时，使用节点上 `docker login` 生成的登录配置，agent 自身不保存凭据；agent 以容器方式运行时，接入命令把该配置文件只读挂载进容器。agent 镜像用到的三个基础镜像（见 D10）地址做成构建参数，迁入内网时改为指向制品库中的同步副本。

### D8 长轮询的平台侧实现

平台用 Spring MVC 的 `DeferredResult`，超时 25 秒后返回 204。本变更没有作业来源，实现为"挂起至超时"，但入口、鉴权、响应格式一次定型。`managed-node-scheduling` 在同一入口接入派发，并在作业入队时唤醒等待中的请求。

### D9 节点凭证的生成与存储

`POST /api/platform/nodes` 创建节点时生成 32 字节随机凭证，写入 `execution_nodes.token`，响应里返回且仅此一次；列表与详情接口不返回该字段。凭证明文存库，与平台内其他凭证（登录密码、上传 token）同一信任等级，内网可信前提下不做哈希。

### D10 agent 镜像

```
ARG BASE_IMAGE=eclipse-temurin:11-jre
ARG BUILDER_IMAGE=maven:3.8-eclipse-temurin-11
ARG DOCKER_CLI_IMAGE=docker:27-cli
FROM ${BUILDER_IMAGE} AS build       # mvn package，产出 target/node-agent.jar
FROM ${BASE_IMAGE}
COPY --from=${DOCKER_CLI_IMAGE} /usr/local/bin/docker /usr/local/bin/docker
COPY --from=build /build/target/node-agent.jar /app/node-agent.jar
ENTRYPOINT ["java", "-jar", "/app/node-agent.jar"]
```

接入命令分两种宿主机，agent 代码相同，只有挂载参数和环境变量不同。

Linux 节点：

```
docker run -d --name stp-agent --restart unless-stopped \
  -v /var/run/docker.sock:/var/run/docker.sock -v /stp-jobs:/stp-jobs \
  -e STP_PLATFORM_URL=http://<平台地址>:<端口> -e STP_NODE_TOKEN=<凭证> \
  <制品库地址>/stp/node-agent:<版本>
```

Windows（Docker Desktop，PowerShell）：

```
docker run -d --name stp-agent --restart unless-stopped `
  -v /var/run/docker.sock:/var/run/docker.sock -v C:\stp-jobs:/stp-jobs `
  -e STP_PLATFORM_URL=http://host.docker.internal:<端口> -e STP_NODE_TOKEN=<凭证> `
  -e STP_JOBS_HOST_DIR=C:\stp-jobs `
  stp/node-agent:<版本>
```

- `STP_PLATFORM_URL` 必须是**容器内**可达的平台地址：Windows 上用 `host.docker.internal`，Linux 上用宿主机 IP 或主机名，不能用 `localhost`。
- 本地开发调试时可以不打包 agent 镜像，直接在宿主机运行 `java -jar node-agent.jar`（本机需有 `docker` 命令），使用同样的环境变量。
- agent 镜像推送到制品库后再分发到各节点，与引擎镜像走同一个仓库。

### D11 作业目录的两个路径

agent 写作业文件的目录（容器内固定挂载为 `/stp-jobs`）和它传给 Docker 的挂载源路径在 Linux 上是同一个，但在 Docker Desktop 上不同：守护进程识别的是宿主机路径（`C:\stp-jobs`），不是 agent 容器里的 `/stp-jobs`。因此新增环境变量 `STP_JOBS_HOST_DIR`（传给 Docker 的宿主机路径），默认与 agent 的作业目录相同，Windows 上单独设置。agent 启动时校验作业目录可写；宿主机路径转换是否正确由 tasks 0.3 实测确认。

## Risks / Trade-offs

- [agent 挂载了 Docker 套接字，等价于节点 root 权限] → 已确认接受；agent 只接受平台下发、且平台生成的作业，不提供任何本地执行入口（`run-job` 需要登录节点手工执行）。
- [容器已退出但 `EXITED` 事件上报失败，agent 又重启] → 已退出的容器不再被认领，事件永久丢失。由平台的"作业丢失"对账兜底（连续两次心跳未上报即判失败），agent 侧在重启时额外清理带标签的已退出容器。
- [作业目录位于宿主机，需要与容器共享] → agent 容器内固定挂载为 `/stp-jobs`，agent 启动时校验该目录可写；Windows 上宿主机路径不同，见 D11。
- [`docker stop` 的宽限期] → 默认 10 秒，超时由 Docker 强制结束，退出码为 137；平台以事件里的 `cancelled` / `timedOut` 标记为准，不看退出码。
- [长轮询被中间设备提前断开] → agent 对非 2xx 响应按"无作业"处理并立即重新轮询，带退避。
- [Windows 的 Docker Desktop 上，宿主机路径与 agent 容器内路径不同，平台地址也不能用 `localhost`] → 由 D10 的 Windows 接入命令与 D11 的 `STP_JOBS_HOST_DIR` 处理；在 tasks 0.3 中实测，路径转换不通则先停下报告。
- [红帽 7 的内核是 3.10，agent 镜像（Temurin 11）与引擎镜像（Node 20、新版 Chrome）在该内核上能否稳定运行没有官方保证] → 迁入内网前在真实节点上验证（tasks 0.4、0.5）；不通过时先向用户报告，再决定更换基础镜像，不擅自改方案。
- [节点上的 Docker CE 版本可能较旧，agent 镜像内置的是较新的 Docker 命令行] → 命令行会与守护进程协商 API 版本，通常可用；在 tasks 0.4 中记录两端版本并实测，不兼容时把 agent 镜像内的命令行版本调整为与节点一致。
- [红帽 7 默认开启 SELinux 与 firewalld] → 作业目录挂载已带 `z` 标签（未启用 SELinux 的主机上会被忽略）；迁入前在 tasks 0.6 中实测，仍有问题时再在接入命令上追加参数或放行规则，并写入接入说明。
- [制品库需要登录才能拉取] → 使用节点上 `docker login` 生成的登录配置，agent 不保存凭据；迁入前在 tasks 0.7 中实测。

## Migration Plan

1. 执行迁移 `V20261214.1__add_execution_nodes.sql`（UTF-8 无 BOM，平台启动时由 Flyway 自动执行），部署平台。
2. sysadmin 创建节点，取得凭证。
3. 在节点上执行接入命令；节点列表中该节点变为在线。
4. 回滚：停止 agent 容器即可，平台侧无状态残留。

## 单测落点

- agent 的 JUnit 5 单测（不依赖 Docker）：`docker run` 参数列表的构造（标签、限制、只读挂载、环境变量逐一 `-e`、不含 shell 拼接）、作业 ID 校验、并发位计算、镜像列表过滤、`run-job` 参数解析；平台客户端用 JDK 自带的 `HttpServer` 起本地假服务测试。
