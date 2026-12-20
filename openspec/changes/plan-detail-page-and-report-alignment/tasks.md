# Tasks: 测试计划独立详情页、执行直达报告与报告查看对齐

## 后端

- [x] T1 Flyway 脚本 `V20261219.1__add_plan_last_report_id.sql`：`test_plans.last_report_id` 建列、索引、存量回填
- [x] T2 `TestPlan` 实体新增 `lastReportId`；`PlanReportService` 创建/删除报告时维护 `last_report_id`
- [x] T3 新增 `PlanUpdateRequest` / `PlanOverviewResponse`；`TestPlanService` 增加 `updateInfo` / `getOverview`
- [x] T4 `CaseDirectoryService.collectDescendantIds` / `resolveDirectoryFilterIds` 与单测
- [x] T5 `TestPlanCaseMapper` / `TestCaseMapper` 分页查询；`TestPlanService` 增加已关联/未关联分页方法
- [x] T6 `TestPlanController` 新增 `PATCH /plans/{id}`、`GET /plans/{id}/overview`、`GET /plans/{id}/cases/paged`、`GET /plans/{id}/cases/unassociated`

## 前端

- [x] T7 `api/plans.ts` / `stores/plans.ts`：新增概览、分页、改名接口；`PlanExecuteResult` 补 `planReportId`；移除 `executingBatches` 相关状态
- [x] T8 新增 `views/plans/detail.vue` 与路由 `/plans/:id`（概览 + 关联用例两页签）
- [x] T9 精简 `views/plans/index.vue`：内联改名、移除结果标签/展开用例/弹窗、执行跳报告页、新建后跳详情
- [x] T10 抽取共享组件 `components/reports/ReportDetailDrawer.vue`，改造 `views/reports/index.vue`
- [x] T11 改造 `views/reports/plans.vue`：`planReportId` 自动打开、running 轮询、用例报告查看报告使用共享抽屉并移除查看记录
- [x] T12 更新 openspec 规格与 verification 资产（test-cases/evidence/report）

## 验证

- [x] T13 后端编译 + 单测（新增目录子孙解析测试）
- [x] T14 前端 type-check / 单测 / build
- [x] T15 运行环境可用时 API 实测与页面冒烟，否则记录未验证项（已在 `verification/evidence.md` 记录：因本地服务为改动前进程未重启，API/E2E 实测未执行）
