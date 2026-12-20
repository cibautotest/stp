# Proposal: 测试计划独立详情页、执行直达报告与报告查看对齐

## 背景 (Why)

测试计划当前所有操作都挤在列表页：折叠展开查看/增删用例、编辑计划信息（弹窗）、编辑计划执行配置（弹窗）、执行时弹进度窗。列表行内又堆了归档/用例数/执行配置/上次执行结果标签，信息密度高、操作路径深，且执行后无法直接看到计划报告。

同时，计划报告抽屉里的用例报告列表「查看报告」还是 `window.open` 打开裸 HTML，与用例报告列表里功能完整的报告详情抽屉（原生报告 / 接口记录 / 根因分析 / 执行记录）不一致。

## 变更内容 (What Changes)

- 新增独立测试计划详情页 `/plans/:id`，含「测试计划概览」「关联测试用例」两个页签：
  - 概览：计划名称与描述内联编辑、创建人/创建时间/更新时间、关联用例数、上次执行结果（成功数/失败数）与上次报告链接、执行按钮、执行配置摘要与配置/清除入口；
  - 关联测试用例：分页列表（名称/所属目录/状态/创建时间/移除），支持目录树筛选（含子目录）与名称模糊搜索；「关联用例」弹窗分页展示项目下未关联用例（同样支持目录树+搜索+多选批量关联）。
- `test_plans` 新增 `last_report_id` 字段记录最新计划报告 ID，概览与列表通过该 ID 关联计划报告拿统计与报告链接；计划报告创建时回写，删除最新计划报告时重置为剩余最新报告。
- 计划列表页精简为纯列表：保留内联改名（编辑图标）、已归档/用例数/已配置执行配置标签，移除上次执行结果标签与执行时间、折叠用例表、编辑弹窗、添加用例弹窗、执行配置弹窗；操作列保留执行/编辑/删除；新建计划弹窗保留，创建成功跳转详情页。
- 计划执行去掉 `BatchProgressDialog` 与 `executingBatches` 状态：执行接口返回的 `planReportId` 直接跳转 `/reports/plans?planReportId=<id>`，计划报告页自动打开该报告抽屉并在运行中轮询刷新。
- 抽取用例报告详情抽屉为共享组件 `ReportDetailDrawer`，用例报告列表与计划报告用例列表统一使用；计划报告用例列表去掉冗余的「查看记录」按钮，只保留「查看报告」。

## Capabilities

### New Capabilities

- `plan-management`：测试计划详情页与概览/关联用例管理、列表页精简与行内改名、执行直达计划报告页。

### Modified Capabilities

- `reports`：计划报告 → 用例报告的「查看报告」与用例报告列表对齐（共享详情抽屉）；计划报告页支持 `planReportId` 自动打开与运行中轮询。

## 影响

- **后端**：`TestPlanController`、`TestPlanService`、`PlanReportService`、`CaseDirectoryService`、`TestCaseMapper`、`TestPlanCaseMapper`、`TestPlan` 实体、新增 `PlanUpdateRequest` / `PlanOverviewResponse`、Flyway `V20261219.1__add_plan_last_report_id.sql`。
- **前端**：新增 `views/plans/detail.vue`、共享 `components/reports/ReportDetailDrawer.vue`；改造 `views/plans/index.vue`、`views/reports/plans.vue`、`views/reports/index.vue`、`api/plans.ts`、`stores/plans.ts`、`router/index.ts`。
- **兼容**：保留 `GET /plans/{id}/cases`、`PUT /plans/{id}`、`POST /plans/{id}/execute` 等既有接口；前端旧编辑弹窗逻辑移除，功能由详情页承接。
