# Proposal: 报告概览页签与执行配置展示

## 背景 (Why)

用例报告详情抽屉目前只有原生报告 / 接口记录 / 根因分析 / 执行记录四个页签，缺少报告基础信息与本次执行配置的统一视图，用户需要打开原生报告或跳转用例详情才能拼凑上下文。计划报告概览页把每个字段做成独立卡片，留白多、信息密度低，且同样没有展示执行配置。

## 变更内容 (What Changes)

- 报告数据新增执行配置快照：`reports.execution_config`、`plan_reports.execution_config`（Flyway），创建报告时记录当次生效的执行配置；历史报告详情接口回退取关联用例 / 计划当前配置并标记 `executionConfigLegacy`。
- 报告详情接口补充关联用例名称 `caseName`。
- 用例报告详情抽屉新增「报告概览」页签并设为默认页签：顶部结果摘要 + 基本信息 + 执行配置，采用典型的标题分隔 definition-list 高密度布局，不使用独立卡片。
- 计划报告「执行概览」调整为「报告概览」：结果摘要（状态 / 成功率 / 各状态计数 + 比例条）+ 基本信息 + 执行配置（未配置时提示沿用各用例自身配置），移除原有卡片网格。

## Capabilities

### Modified Capabilities

- `reports`：报告概览页签、报告基础信息与执行配置快照展示。

## 影响

- **后端**：`Report` / `PlanReport` 实体、`CaseExecutionConfig`、`CaseExecutionService`、`PlanExecutionService`、`ExecutionDispatcher`、`ExecutionReportService`、`PlanReportService`、`ReportService`、`ReportController`；Flyway `V20261220__add_report_execution_config.sql`。
- **前端**：新增 `components/reports/ReportOverview.vue`、`utils/reportOverview.ts`；改造 `components/reports/ReportDetailDrawer.vue`、`views/reports/index.vue`、`views/reports/plans.vue`、`types/index.ts`。
- **兼容**：旧报告没有快照时回退展示当前用例 / 计划配置，不阻断打开；批量合并报告提示按各用例自身配置执行。
