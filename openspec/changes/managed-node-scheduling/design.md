# Design: 平台统一调度执行节点

## Context

动机见 `proposal.md`。本设计依赖前序四个变更已交付的能力：登录缓存随请求携带、`ExecuteRequest.executionModel`、引擎作业模式（`job.json`、`merge.reportId`、退出码约定）、节点内部接口契约（心跳 / 长轮询 / 事件，见 `node-agent` 的 `design.md` D3）。

与设计相关的现状：

- 执行机地址由 `ExecuteServiceUrlResolver` 按"用户级 > 项目级"解析；每条执行的地址落在 `execution_record.execute_service_url`。
- "解析地址 → 调引擎 → 写账本"这段尾巴在三处各写了一遍：`CaseExecutionService.execute`、`CreateAndExecuteService`、`ExecutionService`（旧入口）。前两者是活跃路径，且各自组装 `ExecuteRequest`。
- `DebugExecutionService` 不写账本，用内存 Map 保存 `executionId → 地址`；状态查询在账本查不到时回退到这个 Map。
- 批次：`BatchExecutionService.batchExecute` 与 `PlanExecutionService.executePlanAsync` 逐条调用 `CaseExecutionService.execute(..., batchId, ...)` 并行提交，然后由 `@Async` 线程轮询账本（5 秒 / 3 秒，上限 30 分钟），完成后 `checkAndMergeBatch` 请求执行机合并。
- 状态的三条写入路径：引擎回调 `ExecutionCallbackController`（更新用例与报告，不更新账本）、`ExecutionStatusSyncService` 10 秒轮询引擎（更新账本）、前端轮询到终态后再 POST 一次回调。靠 `reports.execution_id` 去重。
- 前端：`stores/cases.ts` `runCaseAsync` 与创建页调试轮询都是 100 次 × 3 秒（5 分钟）上限；`BatchProgressDialog` 每 3 秒查一次批量进度。

## Goals / Non-Goals

**Goals:**

- 执行方式的分支只出现在一个地方（派发服务），其余代码不感知节点。
- 平台节点链路上，平台到节点方向零请求。
- 账本在数据库里是完整事实，平台重启不丢任何进行中的执行。

**Non-Goals:**

- 登录方式互斥；取消单条用例；节点标签调度（字段预留）；纳管节点的有头模式。

## Decisions

### D1 执行方式判定：个人执行机优先，其次看项目

> 注（2026-12-17）：本判定顺序已由变更 `execution-mode-priority` 修订为项目设置优先、项目未设置时回退个人执行机地址，详见该变更的 `design.md` 与 `specs/execution-dispatch/spec.md`。

```
user.executeServiceUrl 非空  → 本地执行机（现有解析：用户级 > 项目级）
否则 project.execution_mode = LOCAL     → 本地执行机（项目级地址）
否则（PLATFORM）                        → 平台节点
```

理由：今天配置了个人执行机地址的用户，在所有项目上都能跑。如果只看项目设置，这些用户会在未配置地址的项目上从"能跑"变成"走平台节点"，是未告知的行为变化。
备选：只看项目设置 —— 更简单，但破坏上述用户的行为。

### D2 新增 `ExecutionDispatcher` 作为唯一分支点

```
dispatch(DispatchCommand) → executionId
  DispatchCommand { request: ExecuteRequest, userId, projectId, triggerType,
                    batchId?, planId?, caseId, dispatchedContentHash }

  判定执行方式（D1）
    ├─ 本地：resolve → asyncExecute → 写账本（原样搬入）
    └─ 平台：见 D4
```

三条组装路径保留各自的组装逻辑，把"尾巴"换成一次 `dispatcher.dispatch(...)`。批量场景下，调用方在循环前传入 `batchId`，循环后调用 `dispatcher.seal(batchId)` 封口。

### D3 数据模型

```
execution_jobs
  id VARCHAR(128) PK            -- jobId，平台生成
  trigger_type VARCHAR(16)      -- SINGLE / DEBUG / CREATE_AND_EXECUTE / BATCH / PLAN
  batch_id VARCHAR(128)  plan_id VARCHAR(64)  project_id  user_id
  status VARCHAR(16)            -- QUEUED / DISPATCHED / RUNNING / SUCCESS / FAILED / CANCELLED
  node_id BIGINT  engine_version VARCHAR(64)
  item_count INT  max_runtime_sec INT  cancel_requested TINYINT(1) DEFAULT 0
  missed_heartbeats INT DEFAULT 0     -- 对账用：节点在线但未上报本作业的连续心跳次数
  error VARCHAR(1000)  merged_report_id VARCHAR(128)
  created_at  dispatched_at  started_at  finished_at
  INDEX (status, created_at)

execution_job_items
  id BIGINT PK  job_id  seq INT  execution_id VARCHAR(128)  request_json MEDIUMTEXT
  UNIQUE (job_id, seq)  UNIQUE (execution_id)

engine_image_versions
  id BIGINT PK  image VARCHAR(255)  version VARCHAR(64) UNIQUE
  is_current TINYINT(1)  published_by  published_at  remark VARCHAR(255)

projects.execution_mode VARCHAR(16) NOT NULL DEFAULT 'PLATFORM'   -- PLATFORM / LOCAL
execution_record + job_id VARCHAR(128)  node_id BIGINT
```

账本状态沿用现有词表：平台节点链路的记录入队时为 `PENDING`，到终态才变为 `SUCCESS` / `FAILED`。

### D4 平台节点链路的提交

1. 预生成 `executionId`（32 位十六进制）与（新作业的）`jobId`，写入执行请求。
2. 强制 `headless = true`；`executionModel` 为空时取生成模型配置。
3. 写 `execution_record`（`PENDING`，`job_id`，`execute_service_url` 为空）。
4. 追加 `execution_job_items`；作业首次创建时状态为 `QUEUED`，记录当时的当前引擎版本与 `max_runtime_sec = Σ timeout + 600`。
5. 批量与计划在 `seal(batchId)` 时才允许被领取；单条用例在提交时即封口。

作业内用例的顺序即提交顺序。计划路径不再"并行提交"，但代码仍然是循环调用 `dispatch`，由作业承载串行。

### D5 领取发生在长轮询，不在定时任务里

`POST /internal/nodes/poll` 到达时：节点在线且未被禁用、有空位 → 取 `status = QUEUED AND created_at` 最早且 `engine_version ∈ 节点上报的 images` 的作业 → 置 `DISPATCHED`、写 `node_id` 与 `dispatched_at` → 返回载荷。没有则挂起（`DeferredResult`，25 秒），作业封口或有节点上报新镜像时唤醒。

理由：派发时机与节点能力强相关，由节点来领最自然，也不需要额外的调度线程。
备选：独立调度线程扫描 → 需要维护"哪些节点在等"的内存状态，与"平台重启可恢复"的目标相悖。

### D6 账本不单独落 `RUNNING`，展示时推导

引擎对"某条用例开始执行"没有信号（只有结束时的回调）。为避免新增回调类型，平台节点链路的记录从 `PENDING` 直接到终态；状态查询按下表推导展示状态。

| 作业状态 | 用例记录 | 展示 |
|---|---|---|
| QUEUED | PENDING | `queued`，位次 = 队列中排在前面的作业数 + 1 |
| DISPATCHED / RUNNING | PENDING | `queued`，位次 = 同作业中序号更小且未到终态的记录数 + 1 |
| DISPATCHED / RUNNING | 序号最小的 PENDING | `running` |
| 任意 | SUCCESS / FAILED | `completed` / `failed` |

所有按 `status = 'RUNNING'` 统计的地方（`countRunningByBatchId`、批量进度、首页统计）需要把 `PENDING` 计入"未完成"。

### D7 状态查询读账本

`GET /execute/{executionId}/status`：账本记录带 `job_id` → 按上表构造响应（字段与现有 `ExecuteStatusResponse` 一致，增加可选的 `reason` 文案：等待可用执行节点 / 等待具备该引擎版本的执行节点 / 等待前序用例）；否则走现有代理。调试执行在平台节点链路下也写账本（`trigger_type = DEBUG`），不再依赖内存 Map。

### D8 结果回调落账

`ExecutionCallbackController` 在更新用例与报告之后，按 `executionId` 更新账本的终态与耗时；已是终态则跳过。两种执行方式都适用。`ExecutionStatusSyncService` 只轮询 `status = RUNNING` 的记录，平台节点的 `PENDING` 记录天然不会被轮询，无需额外条件。

### D9 对账（定时，每 15 秒）

| 情况 | 判定 | 处理 |
|---|---|---|
| 节点失联 | `last_heartbeat_at` 超过 60 秒 | 节点置离线；其上未完成作业与记录置失败，原因"执行节点失联" |
| 作业丢失 | 节点在线，连续 2 次心跳未上报该作业 | 作业与未完成记录置失败，原因"执行作业丢失" |
| 派发未启动 | `DISPATCHED` 超过 2 分钟无 `STARTED` | 回到 `QUEUED`，清空 `node_id` |
| 取消 | `cancel_requested = 1` | 作业 ID 放入该节点心跳响应的 `cancelJobIds`；收到 `EXITED` 后未完成记录置已取消 |

节点恢复后，agent 心跳里的 `runningJobIds` 若包含平台已终结的作业，心跳响应把该作业放进 `cancelJobIds`，agent 停止并清理容器。
"连续 2 次"的计数存在 `execution_jobs` 的一列里，平台重启不丢。

### D10 批次收尾改为定时扫描（两种执行方式共用）

每 5 秒：取最近 24 小时内没有 `BATCH` 报告的批次，若其全部记录都已到终态，则：

- 平台节点链路：作业已到终态为前提；合并报告 ID 为 `batch-<batchId>`，仅当该报告在平台已存在时把地址写入批次报告；不请求任何节点。
- 本地执行机链路：沿用现有 `doCheckAndMerge`（请求执行机合并）。

随后执行计划结果更新（原 `PlanExecutionService.updatePlanResult` 迁入）。用数据库唯一约束（`reports` 上 `batch_id + type = BATCH` 的唯一索引）保证只收尾一次。`PlanExecutionService.waitForBatchCompletion` 与 `BatchExecutionService.monitorBatchCompletion` 两个 `@Async` 监控删除；`PlanExecutionService.executePlanAsync` 简化为"循环提交 + 封口"。

### D11 镜像发布与版本派发

- `engine_image_versions` 中 `is_current = 1` 的那一行是当前版本；发布即切换。
- 作业入队时把当前版本写入 `engine_version`，之后发布新版本不影响已入队作业。
- 心跳响应的 `desiredImage` 取当前版本；节点拉取后心跳的 `images` 包含它，此后才能领取新版本的作业。

### D12 前端

- 新增 `/nodes`（`meta.role = 'sysadmin'`，菜单项加在 `MainLayout.vue`）：节点列表（名称、状态、并发、运行中作业数、本地镜像、最近心跳）、创建节点（凭证仅显示一次，并给出接入命令）、启用 / 禁用；镜像发布（镜像地址、版本）与版本历史。
- 项目设置页：执行方式单选；选平台节点时收起执行机地址并显示说明。
- 轮询上限：`runCaseAsync` 与调试轮询由 100 次提高到 600 次（两种执行方式一致），避免平台节点的排队与冷启动撞上 5 分钟上限。
- 批量进度对话框：显示等待数；状态文案区分"等待可用节点 / 等待前序用例"。

## Risks / Trade-offs

- [单条执行多出排队与冷启动时间] → 状态查询给出等待原因；实测冷启动数据写入验证证据。
- [`PENDING` 是账本里新出现的中间状态] → 排查所有按 `RUNNING` 查询与统计的 SQL，把 `PENDING` 计入未完成；回归首页统计。
- [前端到终态后仍会 POST 一次回调] → 回调落账对终态幂等，不回退。
- [合并报告"是否已上传"依赖平台存储目录里的文件] → 通过 `ReportService` 判断文件存在；不存在时批次报告不带合并地址，与现状"超时也尝试合并"的结果一致。
- [计划串行后长计划耗时增加] → 作业最大运行时长按用例数计算，不再受 30 分钟限制。
- [`reports` 表新增唯一索引需要清理历史重复的 `BATCH` 行] → 迁移脚本先去重再加索引。
- [本变更体量大] → tasks 按后端内核、对账与收尾、管理接口、前端、验证五段推进，每段可独立编译与验证。

## Migration Plan

1. 确认前序四个变更已上线。
2. 迁移由 Flyway 在平台启动时自动执行：`V20261214.4__add_execution_jobs.sql`（作业表、作业项表、镜像版本表，`execution_record` 加 `job_id` / `node_id`）、`V20261214.5__add_reports_batch_unique.sql`（先去 BOM）与 `V20261215__set_existing_projects_local.sql`。版本号须大于仓库已有的最大版本（实施时为 `20261213`）。
   - 存量项目的执行方式：**升级时已存在的项目全部为 `LOCAL`**，与升级前行为一致；之后新建的项目默认 `PLATFORM`。`V20261214.4` 曾按 `execute_service_url` 是否为空回填，没有项目级地址的项目被设为 `PLATFORM`，这与升级前"依靠用户个人执行机地址执行"的行为不一致，因此追加 `V20261215` 把存量项目统一改为 `LOCAL`（已确认）。
   - 实施时补充的约定：数据库会话时区可能与 JVM 不一致，对账相关的 SQL 一律由 JVM 传入时间，不在 SQL 里用 `NOW()`；取消后的用例在账本中记为 `FAILED`，错误信息为"执行已取消"。
3. 部署平台，发布引擎镜像，创建节点并接入。
4. 新项目与未配置执行机地址的项目自动走平台节点；需要本地执行机的项目在项目设置里切换。
5. 回滚：项目切回"本地执行机"即恢复原链路；平台侧的新表不影响本地链路。

## 单测落点

- 后端 JUnit + Mockito：执行方式判定（个人地址 / 项目 LOCAL / 项目 PLATFORM）；排队位次计算；展示状态映射；批次是否可收尾的判定；对账三种情况的状态转换；发布版本后已入队作业的版本不变。
- 前端 Vitest：状态文案与等待原因的映射函数。
