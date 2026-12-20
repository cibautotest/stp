# Design: 测试计划独立详情页、执行直达报告与报告查看对齐

## 1. 数据模型

- `test_plans` 新增 `last_report_id BIGINT NULL`（索引 `idx_last_report_id`），Flyway 脚本 `V20261219.1__add_plan_last_report_id.sql`：
  - 建列 + 索引；
  - 回填存量：`UPDATE test_plans p SET p.last_report_id = (SELECT MAX(r.id) FROM plan_reports r WHERE r.plan_id = p.id)`。
- `PlanReportService.createPlanReport` 插入计划报告后把 `plan_reports.id` 回写到 `test_plans.last_report_id`（覆盖所有执行入口：手动/定时）。
- `PlanReportService.delete` 删除计划报告后，若删除的正是计划的 `last_report_id`，则重置为同计划剩余最新报告 ID（`ORDER BY id DESC LIMIT 1`），无则 NULL。

## 2. 后端接口

| 接口 | 说明 |
|---|---|
| `PATCH /api/platform/plans/{id}` | 请求体 `PlanUpdateRequest { name?, description? }`，仅更新提供的字段；名称去空格后不能为空（≤100），描述 ≤512。返回更新后的 `TestPlan`。列表行内改名与概览页名称/描述编辑共用。 |
| `GET /api/platform/plans/{id}/overview` | 返回 `PlanOverviewResponse { plan, createdByName, caseCount, lastReport }`；`lastReport` 经 `last_report_id` 调 `PlanReportService.getDetail` 获取（含 successCount/failedCount/cancelCount/totalCases/status/result 等）。 |
| `GET /api/platform/plans/{id}/cases/paged` | 已关联用例分页：`page/size/directoryId/keyword`；按 `test_plan_cases.sort_order` 排序；`directoryId` 含全部子孙目录；`keyword` 按名称 LIKE 模糊匹配。返回 `PageResult<TestCase>`。 |
| `GET /api/platform/plans/{id}/cases/unassociated` | 项目下未关联该计划的用例分页：同样的筛选参数；排除 `test_plan_cases` 中已关联的 case_id；按创建时间倒序。返回 `PageResult<TestCase>`。 |

- 目录子孙解析：`CaseDirectoryService.collectDescendantIds(all, rootId)` 纯函数（含自身），`resolveDirectoryFilterIds(projectId, directoryId)` 查项目目录后调用。
- 分页 SQL 用 Mapper 注解 `<script>` 动态 SQL（`TestPlanCaseMapper.selectPlanCasesPage`、`TestCaseMapper.selectUnassociatedCasesPage`），由 MyBatis-Plus 分页插件自动 count。

## 3. 前端页面

### 3.1 路由
- 新增隐藏路由 `/plans/:id`（`views/plans/detail.vue`），meta.title = 测试计划详情。

### 3.2 计划详情页 `views/plans/detail.vue`
- 顶部返回按钮 + 标题；`el-tabs` 两个页签：
  - **测试计划概览**：名称（内联编辑，编辑图标 → 输入框，Enter/失焦保存、Esc 取消）、描述（内联编辑）、创建人/创建时间/更新时间、关联用例数、上次执行（成功数/失败数/状态/执行时间）、上次报告链接（`router.push('/reports/plans?planReportId=<lastReport.id>')`，无记录显示「暂无执行记录」）；操作：执行（提交后跳 `/reports/plans?planReportId=<planReportId>`）、执行配置（复用 `ExecuteConfirmDialog` config-mode + plan scope）、清除配置；展示执行配置摘要。
  - **关联测试用例**：目录树（含「全部目录」）、名称搜索、分页表格（用例名称跳 `/detail/:id`、所属目录、状态、创建时间、移除二次确认）；「关联用例」按钮打开弹窗（左侧目录树 + 右侧名称搜索 + 分页表格多选 + 确认批量关联，选中父目录含子目录）。
- 执行配置弹窗所需 `texts` 在打开配置时通过 `GET /plans/{id}/cases` 全量取计划内用例文本拼装（沿用旧实现）。

### 3.3 计划列表页 `views/plans/index.vue`
- 按项目分组的纯列表；名称行内改名（编辑图标，保存调用 `PATCH /plans/{id}`）；标签仅保留已归档/用例数/已配置执行配置；操作执行/编辑/删除。
- 新建计划弹窗保留（名称/描述/穿梭框选用例），创建成功 `router.push('/plans/' + id)`。
- 执行调用 `runPlan` 后跳计划报告页；移除进度弹窗及 `executingBatches` 状态。

### 3.4 计划报告页 `views/reports/plans.vue`
- 支持 `route.query.planReportId` 自动打开该报告详情抽屉（打开后清除 query）。
- 抽屉内计划报告为 running 时每 3s 刷新详情；变为终态后停止轮询并刷新用例报告列表与计划报告列表。
- 用例报告列表「查看报告」改用共享抽屉组件，移除「查看记录」按钮及旧步骤抽屉。

### 3.5 共享报告详情抽屉 `components/reports/ReportDetailDrawer.vue`
- 从 `views/reports/index.vue` 抽取 `<el-drawer class="report-detail-drawer">` 及其全部逻辑与样式（原生报告/接口记录/根因分析/执行记录四个页签、Trace 拓扑与日志、根因分析流式渲染）。组件外部包一层 div 保证 scoped 深选择器生效。
- Props：`modelValue`、`report: Report | null`、`initialTab?: 'native'|'api'|'rootCause'|'steps'`；Emits：`update:modelValue`、`stepsFinished`。
- `views/reports/index.vue` 与 `views/reports/plans.vue` 均以同一组件打开报告详情。

## 4. 验证

- 后端 `mvn compile` + 新增单测（目录子孙解析纯函数）+ 相关既有单测。
- 前端 `npm run type-check` / `npm test` / `npm run build`。
- 启动/可用性允许时做 API 实测与页面冒烟；否则在 `verification/evidence.md` 如实记录未验证项。
