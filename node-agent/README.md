# node-agent：执行节点接入说明

执行节点 agent 常驻在安装了 Docker 的机器上，向平台注册为"执行节点"，按平台下发的作业拉起引擎容器（`stp/execute`），监视到容器退出后把结果上报给平台。

- 运行环境：Java 11；节点上需要有 `docker` 命令行
- 镜像：`stp/node-agent:<版本>`（多阶段构建的 `Dockerfile` 在本目录）
- 与平台的接口：`POST /api/platform/internal/nodes/heartbeat`（心跳，默认 10 秒）、`POST /api/platform/internal/nodes/poll`（长轮询领作业）、`POST /api/platform/internal/nodes/jobs/{jobId}/events`（事件上报），请求头 `X-Node-Token`

## 1. 构建镜像

```powershell
docker build --pull=false -t stp/node-agent:dev .
```

Dockerfile 默认基础镜像指向 `docker.m.daocloud.io/library/`（与本机已缓存镜像一致），本机已拉取过一次后再次构建不会访问外网拉镜像；`--pull=false` 明确禁止构建时联网检查基础镜像。

内网可以把三个基础镜像和 Maven 仓库指向制品库：

```powershell
docker build `
  --build-arg BASE_IMAGE=<制品库地址>/eclipse-temurin:11-jre `
  --build-arg BUILDER_IMAGE=<制品库地址>/maven:3.8-eclipse-temurin-11 `
  --build-arg DOCKER_CLI_IMAGE=<制品库地址>/docker:27-cli `
  --build-arg MAVEN_MIRROR=<Maven 仓库地址> `
  -t <制品库地址>/stp/node-agent:<版本> .
```

只构建 jar（不打包镜像）：`cd node-agent; mvn -q package`，产物为 `target/node-agent.jar`。

## 2. 接入节点

先由 sysadmin 在平台上创建节点（`POST /api/platform/nodes`），响应里的凭证只显示这一次。然后按宿主机类型执行一条命令。

Linux 节点：

```bash
docker run -d --name stp-agent --restart unless-stopped \
  -v /var/run/docker.sock:/var/run/docker.sock -v /stp-jobs:/stp-jobs \
  -e STP_PLATFORM_URL=http://<平台地址>:<端口> -e STP_NODE_TOKEN=<凭证> \
  <制品库地址>/stp/node-agent:<版本>
```

Windows（Docker Desktop，PowerShell）：

```powershell
docker run -d --name stp-agent --restart unless-stopped `
  -v /var/run/docker.sock:/var/run/docker.sock -v C:\stp-jobs:/stp-jobs `
  -e STP_PLATFORM_URL=http://host.docker.internal:<端口> -e STP_NODE_TOKEN=<凭证> `
  -e STP_JOBS_HOST_DIR=C:\stp-jobs `
  stp/node-agent:<版本>
```

说明：

- `STP_PLATFORM_URL` 必须是 **agent 容器内**能访问到的平台地址。Windows 上用 `host.docker.internal`；Linux 上用宿主机 IP 或主机名，不要用 `localhost`。
- 作业目录在 agent 容器内固定为 `/stp-jobs`，必须挂载到宿主机，因为引擎容器要挂载其中的作业文件。Windows 上宿主机路径（`C:\stp-jobs`）与容器内路径不同，所以要多设 `STP_JOBS_HOST_DIR`。
- 启动后 60 秒内，平台的节点列表应显示该节点为在线；停止 agent 后 60 秒内变为离线。
- 本地调试可以不打包镜像，直接在宿主机运行 `java -jar node-agent.jar`，环境变量相同（此时 `STP_JOBS_DIR` 是宿主机上的目录）。

### 环境变量

| 变量 | 必填 | 默认值 | 说明 |
|---|---|---|---|
| `STP_PLATFORM_URL` | 是 | — | 平台地址（`platform-service`，默认端口 8081） |
| `STP_NODE_TOKEN` | 是 | — | 创建节点时下发的凭证 |
| `STP_JOBS_DIR` | 否 | `/stp-jobs` | agent 写作业文件的目录，启动时校验可写 |
| `STP_JOBS_HOST_DIR` | 否 | 同 `STP_JOBS_DIR` | 传给 Docker 的宿主机路径，Windows 上需要设置 |
| `STP_NODE_NAME` | 否 | 主机名 | 心跳中上报的名称 |
| `STP_MAX_CONCURRENT` | 否 | `2` | 同时运行的作业容器数 |
| `STP_MEMORY_LIMIT` | 否 | `2g` | 单个作业容器的内存上限 |
| `STP_CPU_LIMIT` | 否 | `2` | 单个作业容器的 CPU 上限 |
| `STP_SHM_SIZE` | 否 | `1g` | 单个作业容器的共享内存大小（Chrome 需要） |
| `STP_HEARTBEAT_INTERVAL_MS` | 否 | `10000` | 心跳间隔 |
| `STP_MONITOR_INTERVAL_MS` | 否 | `2000` | 检查作业容器是否退出/收到取消的间隔 |
| `STP_POLL_TIMEOUT_MS` | 否 | `30000` | 长轮询的超时（平台侧 25 秒无作业即返回 204） |

### 作业容器的运行方式

每个作业一个全新的引擎容器，跑完即退出并被删除：

- 容器名 `stp-job-<作业ID>`，标签 `stp.job.id=<作业ID>`
- 作业目录以只读方式挂载到 `/stp/job`（挂载带 `z` 标签，兼容开启 SELinux 的主机）
- 作业容器里的平台回调地址（`PLATFORM_BASE_URL`、`PLATFORM_CALLBACK_URL`、`PLATFORM_REPORT_UPLOAD_URL` 等）由 agent 用自身配置的 `STP_PLATFORM_URL` 重写，不再依赖容器内解析 `host.docker.internal`
- `--add-host=host.docker.internal:host-gateway` 仅在 Docker 20.10+ 注入，作为 `host.docker.internal` 解析兜底（例如作业配置里仍带 `host.docker.internal` 的 Kafka 地址）；更老的 Docker 守护进程不支持该取值（会报 `invalid ip address in add-host "host-gateway"`），agent 会自动省略该参数并打告警日志，此时作业配置里的 Kafka 等地址需直接写节点可达地址，或升级节点 Docker 到 20.10+
- 资源限制：内存、CPU、共享内存、进程数上限（512）；丢弃全部 Linux 能力（`--cap-drop ALL`），禁止提权（`no-new-privileges`）
- 以非 root 用户运行，容器内没有宿主机的其他目录
- agent 不拉取镜像：`docker run` 带 `--pull=never`，节点本地缺少平台配置的镜像时直接启动失败并上报错误
- agent 重启后，会按标签重新认领仍在运行的作业容器，并清理已退出的作业容器

## 3. 手工运行一个作业（排查用）

一次性模式不连接平台，直接用指定的镜像运行一个作业文件，结束后打印退出码和日志尾部：

```bash
java -jar node-agent.jar run-job --job-file <作业文件路径> --image stp/execute:<版本> [--env <KEY=VALUE 文件>]
```

作业文件的格式见 `execute-service/src/job/schema.ts`（`jobId`、`items[]`、可选的 `merge`）。引擎容器需要的环境变量（大模型配置、平台地址、`REPORT_UPLOAD_TOKEN` 等）通过 `--env` 指定的文件传入，一行一个 `KEY=VALUE`。

## 4. 迁入内网前的检查项（红帽 7）

以下几项没有在 Windows 上验证过，首次部署到内网节点时逐项确认；任何一项不通过，先停下并反馈，再决定是否调整镜像或接入参数。

| 检查项 | 做法 | 不通过时 |
|---|---|---|
| agent 镜像能否运行 | `docker run --rm <agent 镜像> java -version`；记录节点上 Docker CE 的版本与存储驱动 | 红帽 7 内核为 3.10，`eclipse-temurin:11-jre` 在该内核上能否运行没有官方保证；不能运行则更换基础镜像后重新构建 agent 镜像 |
| 引擎镜像能否启动 Chrome | `docker run --rm <引擎镜像> google-chrome --version`，再运行一个最小的 Playwright 脚本 | 停下并反馈，不要继续接入 |
| SELinux | `getenforce`；强制模式下确认带 `z` 标签的作业目录挂载后容器内可读，agent 能连接 Docker 套接字 | 仍有问题时在本说明中补充需要追加的参数 |
| firewalld | 确认作业容器能访问平台地址 | 不通时放行作业容器到平台地址的出站访问，并在本说明中记录规则 |
| 引擎镜像 | 节点上执行 `docker images`，确认已有平台配置的完整镜像名 | 在节点上手工 `docker pull` / `docker load` / 本地构建；agent 不拉取镜像 |
