# 设计说明

## 数据模型

- `reports` 新增：`user_id`、`trigger_type`（`manual/scheduled`）、`environment_id`、`started_at`、`finished_at`、`plan_report_id`。
- 新增 `plan_reports`：计划报告名称/计划快照/batchId/项目/环境/执行人/执行方式/状态（`running/completed/cancel`）/起止时间/耗时/用例总数/成功数/失败数/取消数/合并报告地址。
- 历史 `reports.status` 映射到新枚举；历史混合 `BATCH` 报告标记为 `LEGACY_BATCH`；可回填的环境、开始时间、执行人、执行方式从 `execution_record` / `execution_jobs` 回填。

## 报告预创建与回调

- 执行请求新增 `reportId`；`ExecutionDispatcher` 在派发前创建用例报告（单条/批量/定时用例集为 `starting`；计划内用例由 `PlanExecutionService` 预先批量创建为 `pending`）。
- 平台节点链路预生成 executionId，本地链路在执行机返回后回填；`ExecutionReportService.bindExecutionId` 关联 `api_exchange`。
- 执行引擎 `Worker.execute` 在开始执行前调用 `POST /api/platform/callback/execution-started`，终态回调带 `reportId`。
- `ExecutionCallbackController` / `ExecutionStatusSyncService` / `ExecutionJobStateService` 统一收敛报告：`starting|pending|running → running → success|error|cancel`；终态幂等，`cancel` 状态后续回调不覆盖状态。

## 计划与批量

- 手动测试计划：控制器同步调用 `PlanExecutionService.preparePlanExecution` 创建计划报告与全部 `pending` 用例报告，再异步提交；计划取消置计划报告与未终态用例报告为 `cancel`，并通知平台作业/本地执行机取消。
- 计划收尾：`PlanReportService.scanRunningPlanReports` 每 5 秒扫描，全部关联用例终态后计算计数并置 `completed`；`BatchFinalizationService` 将合并报告地址回写 `plan_reports`。
- 手动批量/定时用例集：`BatchExecutionService` / `ScheduledTaskTriggerService` 预创建 `reports.type='BATCH'`，`BatchFinalizationService` 更新其状态与合并地址；计划批次不再写 `BATCH` 报告。
- 定时任务（含立即执行）统一记 `trigger_type=scheduled`，执行人取任务 `owner_user_id`。

## 权限与删除

- 用例报告列表/改名/删除、计划报告详情/改名/取消/删除均按项目访问权限校验（sysadmin 全量）。
- 用例报告仅终态可删；计划内用例报告禁止在用例报告接口单独删除；计划报告仅 `completed/cancel` 可删，删除级联关联用例报告、归档 HTML、接口记录、根因分析及计划合并 HTML。

## 前端

- 路由 `/reports` 重定向 `/reports/cases`；侧边栏拆分“测试用例报告”“测试计划报告”。
- 用例报告页新增筛选、改名、状态列、执行人/方式/环境/结束时间列，非终态 5 秒轮询。
- 计划报告页提供列表、详情抽屉（执行概览 + 用例报告页签）、停止执行、改名、删除、轮询刷新。
