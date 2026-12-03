# scheduled-tasks Specification

## Purpose
定义定时任务（测试计划 / 用例集）的数据模型、调度可靠性、权限与生命周期管理要求。

## Requirements

### Requirement: 定时任务实体与执行对象

系统 SHALL 提供定时任务实体 `scheduled_task`，必属单一项目，`target_type` SHALL 为 `PLAN` 或 `CASE`：

- `PLAN`：引用一个 `plan_id`，执行时取计划内的用例；
- `CASE`：引用一组用例快照（`scheduled_task_cases`，含 `sort_order`），允许跨目录但 MUST 同项目。

任务 SHALL 包含：名称（≤128）、cron 表达式（5 段 分 时 日 月 周）、可选 `environment_id`、`enabled` 开关、创建者 `owner_user_id`、描述（≤500）。

#### Scenario: 创建计划类定时任务
- **WHEN** 用户提交 `{"name":"每日回归","projectId":"P1","targetType":"PLAN","planId":"plan-1","cronExpression":"0 2 * * *"}`
- **THEN** 返回 201，任务 `enabled=1` 且 Quartz 中立即出现对应触发器

#### Scenario: 用例集任务跨项目拒绝
- **WHEN** 提交的 `caseIds` 中存在与 `projectId` 不同项目的用例
- **THEN** 返回 400，错误信息说明用例必须属于同一项目

#### Scenario: 用例快照为静态
- **WHEN** 任务创建后项目内新增用例
- **THEN** 该任务的执行集合不自动包含新用例，除非编辑任务

### Requirement: cron 校验与下次执行时间

保存任务时系统 SHALL 用 `CronExpression` 校验表达式且 MUST 能计算出下一次触发时间，否则返回 400。系统 SHALL 提供 cron 预览接口，返回未来 N 次（默认 5）触发时间。时区固定 `Asia/Shanghai`，不支持任务级时区。

#### Scenario: 非法 cron 拒绝
- **WHEN** 提交 `cronExpression = "0 25 * * *"`
- **THEN** 返回 400 且不写库、不注册触发器

#### Scenario: 预览未来触发时间
- **WHEN** 调用 cron-preview，`cron = "0 2 * * *"`、`count = 5`
- **THEN** 返回 5 个按天递增、均为 02:00 的时间点

### Requirement: 调度可靠性（Quartz JDBC）

系统 SHALL 使用 Quartz JDBC JobStore 持久化触发器，`scheduled_tasks` 为任务定义唯一事实源，运行态（下次触发时间、暂停状态）以 Quartz 为准且不冗余存储。

- 应用启动后 SHALL 自动对齐：启用但无触发器的任务补注册；cron 与库中不一致的 reschedule；库中已删除/禁用任务的触发器 SHALL 被移除（`unscheduleJob`）；
- 错过触发 SHALL NOT 补跑（misfire `DO_NOTHING`）；
- 同一任务上一轮运行实例仍为 `RUNNING` 时，本次触发 SHALL 跳过，并写入 `status=SKIPPED` 的运行实例 + 更新 `last_skipped_at`。

#### Scenario: 重启后触发器仍在
- **WHEN** 服务重启后到达触发时间
- **THEN** 任务按原 cron 正常触发，无需手工重建

#### Scenario: 修改 cron 立即生效
- **WHEN** 把 `0 2 * * *` 改为 `0 3 * * *` 并保存
- **THEN** Quartz 触发器被 reschedule，下次执行时间为次日 03:00

#### Scenario: 上轮未结束则跳过
- **WHEN** 任务上一轮运行实例仍为 RUNNING，且到达新的触发时间
- **THEN** 新增一条 SKIPPED 运行实例，不提交任何用例执行

#### Scenario: 禁用后不再触发
- **WHEN** 用户关闭 `enabled`
- **THEN** 触发器被移除，`下次执行` 显示为空；重新启用后按原 cron 重新注册

### Requirement: 定时任务生命周期与权限

系统 SHALL 按项目可访问性控制定时任务的列表、创建、编辑、删除、启停与立即执行（非 sysadmin 走 `getAccessibleProjectIds`，sysadmin 不限）。删除任务 SHALL 逻辑删除并移除 Quartz 触发器。删除被引用的用例/计划 SHALL NOT 被阻止，触发时自动剔除已删除用例。

#### Scenario: 无权项目不可见
- **WHEN** 非 sysadmin 用户请求不属于其可访问项目的任务列表
- **THEN** 返回 400/403 或空列表，且不能创建该项目下的任务

#### Scenario: 用例被删除后触发
- **WHEN** 任务的 8 条用例中有 2 条已被删除，到达触发时间
- **THEN** 执行剩余 6 条，运行实例 `error_message` 记录「已剔除 2 条已删除用例」

#### Scenario: 全部用例被删除
- **WHEN** 任务引用的用例全部被删除，到达触发时间
- **THEN** 运行实例状态为 `NO_CASES`，不提交执行，任务 `last_run_status=NO_CASES`
