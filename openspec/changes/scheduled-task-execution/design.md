# 设计：测试用例 / 测试计划的定时任务执行

## Context

- `PlatformApplication` 已有 `@EnableScheduling` / `@EnableAsync`；当前唯一 `@Scheduled` 是 `ExecutionStatusSyncService.syncExecutionStatuses()`（fixedRate 10s 轮询 RUNNING 记录）。**无线程池配置**，`@Async` 走 Spring 默认 `SimpleAsyncTaskExecutor`。
- `PlanExecutionService.executePlanAsync(planId, batchId, userId, environmentId)` 已实现"提交全部用例 → 轮询批次 → 合并报告 → 回写计划结果"，但内部 `updatePlanResult` 为 private，且会自建 batchId 的是 Controller。
- `BatchExecutionService.batchExecute(caseIds, userId, environmentId)` 自建 batchId、校验同项目、提交、`monitorBatchCompletion` 异步合并；`checkAndMergeBatch(batchId, planName)` 幂等合并。
- `CaseExecutionService.execute(caseId, customYaml, batchId, headless, userId, executionMode, options)` 返回 executionId，内部 `executeServiceUrlResolver.resolve(userId, projectId)`（用户级优先 → 项目级 → 抛"未配置执行机"）。
- `execution_record` 有 `batch_id`、`execution_id`、`status`；`getBatchProgress(batchId)` 已能给出批次进度与合并报告 URL；`BatchProgressDialog` 前端组件已存在（3s 轮询）。
- 首页 `views/home/index.vue` 纯前端聚合，无"执行中"区块。

## Goals / Non-Goals

**Goals**

- 用例集与测试计划都能按 cron 无人值守执行，产出与手动执行同口径的批次、报告与状态。
- 调度可靠：重启不丢、cron 变更立即生效、不重复触发、不补跑错过的周期。
- 失败可见：运行实例落库，首页与列表页都能看到失败/跳过原因。

**Non-Goals**

- 失败通知、报告来源标签、动态目录、一任务多 cron、任务级时区。
- 集群部署（QRTZ 表与 `isClustered` 配置已预留，本次 `false`）。

## Decisions

### D1 调度引擎：Quartz + JDBC JobStore

引入 `spring-boot-starter-quartz`（由 Boot 2.7.18 管理 Quartz 2.3.2），`spring.quartz.job-store-type=jdbc`，`initialize-schema=never`，QRTZ 表由 `V20261204__add_quartz_tables.sql` 建立（Quartz 官方 MySQL InnoDB DDL）。

- **职责边界**：`scheduled_tasks` 是任务定义（名称、目标、cron、环境、启用、创建者）的唯一事实源；运行态（下次触发时间、触发器是否暂停）以 `QRTZ_TRIGGERS` 为准，本表**不冗余** `next_fire_time`，避免双写不一致。
- **对齐器**：`ApplicationReadyEvent` 时扫描 enabled 任务 → 无触发器则注册、cron 与 DB 不一致则 reschedule；Quartz 中 `scheduled-task` 组内 DB 不存在的 trigger → unschedule。CRUD 复用同一段注册逻辑。
- **Job 装配**：Quartz 自行实例化 Job，不保证经过 Spring 装配链路，因此新增 `config/SpringContextHolder`（`ApplicationContextAware`），`ScheduledTaskJob` 通过它取 `ScheduledTaskTriggerService`。
- **Boot 自动配置注意**：不要在 `spring.quartz.properties` 里显式设置 `org.quartz.jobStore.class`，否则 Boot 不会注入数据源，启动报 `DataSource name not set`；由 `job-store-type=jdbc` 交给 Boot 使用 `LocalDataSourceJobStore`。

### D2 错过触发与重叠执行

- `CronScheduleBuilder.cronSchedule(cron).withMisfireHandlingInstructionDoNothing()`：停机期间错过的周期不补跑。
- 不用 `@DisallowConcurrentExecution`（它会静默丢弃），改为 Job 内检查：存在 `task_id = ? AND status = 'RUNNING'` 的运行实例 → 写入一条 `status=SKIPPED` 的运行实例并更新 `scheduled_tasks.last_skipped_at`，不提交执行。
- 跨任务不限制并发，最终由执行机 `WORKER_CONCURRENCY` 限流。

### D3 数据模型

`scheduled_tasks`（`deleted` 逻辑删除）：

| 列 | 说明 |
|---|---|
| `id` VARCHAR(64) | ASSIGN_ID |
| `project_id` VARCHAR(64) | 必填，单项目 |
| `name` VARCHAR(128) / `description` VARCHAR(500) | |
| `target_type` VARCHAR(16) | `PLAN` / `CASE` |
| `plan_id` VARCHAR(64) | `target_type=PLAN` 时必填 |
| `cron_expression` VARCHAR(64) | 5 段（分 时 日 月 周） |
| `environment_id` VARCHAR(64) | 可空 = 跟随各用例/项目当前环境 |
| `owner_user_id` BIGINT | 创建者，触发时解析执行机 |
| `enabled` TINYINT(1) | 默认 1 |
| `last_run_at` / `last_run_status` / `last_batch_id` / `last_skipped_at` / `last_error` | 列表页展示 |

`scheduled_task_cases`（`task_id`, `case_id`, `sort_order`，`uk_task_case`）：用例快照，与 `test_plan_cases` 同构，支持反查。

`scheduled_task_run`（`id`, `task_id`, `batch_id`, `trigger_source`(`CRON`/`MANUAL`), `status`(`RUNNING`/`SUCCESS`/`FAILED`/`SKIPPED`/`NO_CASES`), `total_cases`, `success_count`, `failed_count`, `trigger_time`, `finished_at`, `error_message`）。

- 运行实例是首页"执行中的定时任务"的可枚举主体，也是任务执行历史的数据源；进度数字实时从 `execution_record` 按 `batch_id` 聚合，不在 run 表冗余实时进度。
- **定时来源不做全链路标记**：报告中心/用例执行历史不加列，靠 `batchId` → `scheduled_task_run` 回溯。

### D4 触发执行语义

`ScheduledTaskJob`（Quartz Job）→ `ScheduledTaskTriggerService.trigger(taskId, triggerSource)`：

1. 二次查库校验任务存在且 `enabled=1`（防禁用/删除后仍被已触发的 Job 执行）；
2. 重叠检查（见 D2），命中则写 SKIPPED 并返回；
3. 解析目标用例集合：
   - `PLAN`：`test_plan_cases` 按 `sort_order` 取 caseId；计划不存在/已删 → FAILED「计划已删除」；
   - `CASE`：`scheduled_task_cases` 快照；
   - 统一用 `testCaseMapper.selectBatchIds` 过滤（MyBatis-Plus 逻辑删除自动剔除），差集记为"已剔除 N 条已删除用例"写进 `error_message`；
   - 结果为空 → `NO_CASES`。
4. 写 RUNNING 运行实例，生成 `batchId`；
5. `executeServiceUrlResolver.resolve(ownerUserId, projectId)`，失败 → FAILED「未配置执行机」（异常信息原样落 `error_message`）；
6. 逐条 `caseExecutionService.execute(caseId, null, batchId, true, ownerUserId, null, ExecutionOptions.of(environmentId, null))`，`headless` 强制 true；单条提交异常计入失败数并记录首条原因；
7. 交给 `ScheduledTaskRunWatcher.watch(runId, batchId, taskId, planId)`（`@Async("scheduledTaskExecutor")`）轮询 `countRunningByBatchId == 0`（5s 间隔，上限 60min）→ 统计 SUCCESS/FAILED → `batchExecutionService.checkAndMergeBatch(batchId, taskName)` 合并报告 → 回写运行实例与任务 `last_*`；`PLAN` 类型额外调用 `planExecutionService.updatePlanExecutionResult(...)` 回写计划结果。

### D5 执行身份与环境

- 执行机解析：`ownerUserId` 优先，失败回退 `null`（纯项目级），再失败记 FAILED 并**不自动重试**（等下一个周期）。
- 环境：任务 `environment_id` 可空，空则沿用"各用例/项目当前环境"（与手动执行一致，不做环境快照）。
- headless 强制 true，任务不提供开关。
- 项目被删除（`projects.deleted=1`）→ FAILED 且自动把任务 `enabled=0`，避免每周期刷一条失败。

### D6 cron 表达与校验

- 存储 5 段（分 时 日 月 周），时区固定 `Asia/Shanghai`（`PlatformApplication` 已设默认时区）。
- 保存前 `CronExpression.isValidExpression` + 至少能算出下一次触发时间，否则 400。
- 提供 `/cron-preview` 接口：入参 cron + count(default 5)，返回 `cronExpression`、`description`（中文近似描述，前端也可覆写）、`nextTimes[]`。
- 前端快捷模式（每天/每周/每月/自定义）拼装 5 段表达式，自定义模式允许直接编辑原文。

### D7 权限

沿用测试计划口径：列表按 `projectService.getAccessibleProjectIds(userId, role)` 过滤，创建/编辑/删除/启停/立即执行校验项目可访问（非 sysadmin），sysadmin 不限。不做对象级"仅创建者可改"。

### D8 首页看板

`GET /api/platform/schedule-tasks/overview` 一次返回：

- `running[]`：`status=RUNNING` 的运行实例 + 任务名/类型/项目名 + 实时聚合的成功/失败/总数 + `startedAt`；
- `upcoming[]`：最多 3 条启用任务的 `getNextFireTime()`；
- `recentFailed[]`：最近 24h `FAILED`/`SKIPPED`（`SKIPPED` 文案「因上一轮未结束跳过」）。

前端：统计卡下方全宽卡片，10s 轮询（仅首页 `onMounted` 启动、`onUnmounted` 清理），「查看进度」打开现有 `BatchProgressDialog`，「查看任务」跳 `/schedule-tasks`；无数据时显示空态文案而非隐藏。

### D9 线程池

新增 `config/SchedulingPoolConfig`：
- `scheduledTaskExecutor`（`ThreadPoolTaskExecutor`，core 2 / max 8 / queue 50），仅供 `ScheduledTaskRunWatcher` 使用；
- 现有 `@Async` 默认执行器不动（避免影响 `PlanExecutionService` 30 分钟等待的行为）。

## Risks / Trade-offs

| 风险 | 缓解 |
|---|---|
| Quartz JDBC 表需在每套环境手工建表（无 Flyway） | 提供独立 SQL 文件并写入部署清单；`initialize-schema=never` 避免与手工建表冲突 |
| 运行实例 watcher 最多占用 60min 线程 | 专用小线程池（core 2），不挤占既有异步任务 |
| 触发时无用户上下文，任务被创建者停用/离职后执行机解析失败 | 回退项目级执行机；双失败则记 FAILED 可见 |
| 定时任务持续执行会覆盖用例缓存 | 这是既有设计意图（缓存越跑越准）；`dispatched_content_hash` 的 STALE 保护对定时提交同样生效 |
| 首页轮询增加请求量 | 10s 一次、仅首页挂载时轮询；接口单次 3 段聚合，查询均走索引 |
