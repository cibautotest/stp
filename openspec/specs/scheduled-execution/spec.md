# scheduled-execution Specification

## Purpose
定义定时任务触发后如何执行用例、如何收口结果、以及失败与跳过的可观测痕迹。

## Requirements

### Requirement: 定时触发走批次语义

每次定时触发 SHALL 生成独立 `batchId`，批次内用例经由既有 `CaseExecutionService` 提交（强制 `headless=true`），进度聚合与合并报告 MUST 与手动批量执行同口径。每次触发 SHALL 落一条 `scheduled_task_run` 运行实例（`batch_id`、`trigger_source`、`status`、`total_cases`、`success_count`、`failed_count`、`trigger_time`、`finished_at`、`error_message`）。

#### Scenario: 计划类任务触发
- **WHEN** `target_type=PLAN` 的任务到达触发时间且计划含 5 条用例
- **THEN** 生成 1 个 batchId，提交 5 条用例，运行实例 `status=RUNNING`、`total_cases=5`

#### Scenario: 单条用例集任务也走批次
- **WHEN** `target_type=CASE` 且只含 1 条用例
- **THEN** 仍生成 batchId 并可在批次进度弹窗中查看，报告类型为批次合并报告

### Requirement: 执行身份与环境解析

触发时无登录用户，系统 SHALL 用任务创建者 `owner_user_id` 解析执行机（用户级优先 → 项目级回退），均失败则本次运行记 `FAILED` 且不自动重试。任务 `environment_id` 为空时 SHALL 沿用各用例/项目当前环境。headless SHALL 强制为 true 且不提供开关。

#### Scenario: 创建者有专用执行机
- **WHEN** 创建者用户配置了执行机地址，任务触发
- **THEN** 用例提交到该用户级执行机

#### Scenario: 创建者无执行机配置
- **WHEN** 创建者未配置执行机但项目配置了
- **THEN** 回退使用项目级执行机，运行正常

#### Scenario: 均未配置执行机
- **WHEN** 用户级与项目级执行机都为空
- **THEN** 运行实例 `FAILED`，`error_message` 包含「未配置执行机」，任务 `last_run_status=FAILED`

#### Scenario: 指定环境
- **WHEN** 任务配置了 `environment_id` 并触发
- **THEN** 批次内所有用例按该环境解析变量

### Requirement: 结果收口与失败可见

批次内所有用例执行完成后，系统 SHALL 统计成功/失败数、触发合并报告、回写运行实例与任务 `last_run_at/last_run_status/last_batch_id/last_error`；`PLAN` 类型还 SHALL 回写计划的 `last_executed_at/last_execution_result/last_batch_id`。项目已删除时 SHALL 记 `FAILED` 并自动禁用该任务。

#### Scenario: 全部成功
- **WHEN** 批次内 5 条用例全部 SUCCESS
- **THEN** 运行实例 `status=SUCCESS`、`success_count=5`，计划结果 `PASSED`，生成批次合并报告

#### Scenario: 部分失败
- **WHEN** 批次内 2 条 FAILED、3 条 SUCCESS
- **THEN** 运行实例 `status=FAILED`、`failed_count=2`，计划结果 `2_FAILED`，首页「最近失败」可见

#### Scenario: 项目被删除
- **WHEN** 任务所属项目 `deleted=1` 时触发
- **THEN** 运行实例 `FAILED`「项目已删除」，任务 `enabled` 置 0

### Requirement: 立即执行（手动触发一次）

系统 SHALL 提供「立即执行」操作，复用同一触发入口，产生 `trigger_source=MANUAL` 的运行实例，且 MUST NOT 影响 cron 排期。

#### Scenario: 立即执行不影响排期
- **WHEN** 用户点击「立即执行」，随后到达原 cron 触发时间
- **THEN** 手动运行与定时运行各产生一条运行实例，cron 下次执行时间不因手动执行而偏移
