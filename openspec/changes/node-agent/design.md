# Design: 执行节点 agent 与节点接入

## Context

动机见 `proposal.md`。与设计相关的现状与约定：

- 控制面约定：节点只主动连平台。平台到引擎现有的 4 个调用（提交、查状态、取消、合并）在平台节点链路上都不再使用。
- 平台内部接口的现有写法：`SecurityConfig` 逐条 `permitAll`，凭证在 Controller 内手工比对请求头（`X-Report-Upload-Token`），不是拦截器。
- 引擎作业模式的输入是一份 `job.json`（见 `engine-job-mode`），所需的环境变量由外部注入。
- 仓库的 Node 工程约定：TypeScript、ESM、`tsc` 构建、Vitest、pnpm。

## Goals / Non-Goals

**Goals:**

- 节点上除 Docker 外不安装任何东西；agent 的接入是一条 `docker run`。
- agent 与平台之间的全部交互只有三个内部接口，契约在本设计里定死，供 `managed-node-scheduling` 直接实现派发。

**Non-Goals:**

- 作业的生成、派发规则、账本（`managed-node-scheduling`）。
- agent 的高可用：一个节点一个 agent。

## Decisions

### D1 技术栈与位置：Node + TypeScript，顶层新目录 `node-agent/`

与执行引擎同一技术栈和工具链（ESM、`tsc`、Vitest、pnpm），团队只需要维护一种 Node 工程。作为独立组件放在仓库顶层，与 `execute-service/` 平级，不塞进引擎目录（两者的发布节奏不同）。
备选：Go 单二进制 —— 部署更轻，但团队当前没有 Go 工程，引入新语言的收益不足以抵消维护成本。

### D2 用 Docker CLI 而不是 Docker SDK

agent 通过 `child_process` 调用 `docker run / inspect / logs / stop / rm / pull / ps`。理由：出问题时可以照着日志里的命令手工复现，行为对运维透明；不需要引入 `dockerode` 等依赖。所有命令以参数数组形式传递，不经 shell，作业 ID 先做字符校验。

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
- 本变更中平台对 `poll` 恒返回 204；`events` 只记日志。派发与账本在 `managed-node-scheduling` 中实现，契约不变。

### D4 作业容器的运行参数

```
docker run -d
  --name stp-job-<jobId>
  --label stp.job.id=<jobId>
  --memory <STP_MEMORY_LIMIT, 默认 2g>  --cpus <STP_CPU_LIMIT, 默认 2>  --pids-limit 512
  --cap-drop ALL  --security-opt no-new-privileges
  --network bridge（默认）
  -v <作业目录>:/stp/job:ro
  -e <载荷 env 的每一项>  -e CHROMIUM_SANDBOX=false
  <image> npm run job
```

不加 `--rm`：agent 需要在容器退出后读取退出码与日志，读完再 `docker rm`。不挂载 Docker 套接字、宿主机根目录或任何其他路径到作业容器。

### D5 agent 内部状态机

```
            ┌──────────────── 长轮询（有空位时）────────────────┐
            │                                                    │
  空闲 ─────┘                                               领到作业
                                                        │
                                            写 job.json（0600，原子写）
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

### D8 长轮询的平台侧实现

平台用 Spring MVC 的 `DeferredResult`，超时 25 秒后返回 204。本变更没有作业来源，实现为"挂起至超时"，但入口、鉴权、响应格式一次定型。`managed-node-scheduling` 在同一入口接入派发，并在作业入队时唤醒等待中的请求。

### D9 节点凭证的生成与存储

`POST /api/platform/nodes` 创建节点时生成 32 字节随机凭证，写入 `execution_nodes.token`，响应里返回且仅此一次；列表与详情接口不返回该字段。凭证明文存库，与平台内其他凭证（登录密码、上传 token）同一信任等级，内网可信前提下不做哈希。

### D10 agent 镜像

```
FROM node:20-bookworm-slim
COPY --from=docker:27-cli /usr/local/bin/docker /usr/local/bin/docker
COPY dist/ node_modules/          # 仅生产依赖
ENTRYPOINT ["node", "dist/index.js"]
```

接入命令：

```
docker run -d --name stp-agent --restart unless-stopped \
  -v /var/run/docker.sock:/var/run/docker.sock -v /stp-jobs:/stp-jobs \
  -e STP_PLATFORM_URL=http://<平台地址> -e STP_NODE_TOKEN=<凭证> \
  <仓库>/stp/node-agent:<版本>
```

## Risks / Trade-offs

- [agent 挂载了 Docker 套接字，等价于节点 root 权限] → 已确认接受；agent 只接受平台下发、且平台生成的作业，不提供任何本地执行入口（`run-job` 需要登录节点手工执行）。
- [容器已退出但 `EXITED` 事件上报失败，agent 又重启] → 已退出的容器不再被认领，事件永久丢失。由平台的"作业丢失"对账兜底（连续两次心跳未上报即判失败），agent 侧在重启时额外清理带标签的已退出容器。
- [作业目录位于宿主机，需要与容器共享] → 使用固定挂载点 `/stp-jobs`，agent 启动时校验该目录可写。
- [`docker stop` 的宽限期] → 默认 10 秒，超时由 Docker 强制结束，退出码为 137；平台以事件里的 `cancelled` / `timedOut` 标记为准，不看退出码。
- [长轮询被中间设备提前断开] → agent 对非 2xx 响应按"无作业"处理并立即重新轮询，带退避。

## Migration Plan

1. 执行迁移 `V20261128__add_execution_nodes.sql`（先去 BOM），部署平台。
2. sysadmin 创建节点，取得凭证。
3. 在节点上执行接入命令；节点列表中该节点变为在线。
4. 回滚：停止 agent 容器即可，平台侧无状态残留。

## 单测落点

- agent Vitest（不依赖 Docker）：`docker run` 参数数组的构造（标签、限制、只读挂载、环境变量逐一 `-e`、不含 shell 拼接）、作业 ID 校验、并发位计算、镜像列表过滤、`run-job` 参数解析。
