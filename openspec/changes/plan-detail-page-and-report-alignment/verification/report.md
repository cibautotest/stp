# 验收结论报告

## 结论

本次「测试计划独立详情页、执行直达报告与报告查看对齐」功能已按确认方案完成代码落地，编译与自动化检查通过；**运行时 API 实测与浏览器端到端冒烟未执行**（原因见下方未验证项），部署前需在测试环境按 `test-cases.md` 的 B2–B5、F1–F7 补跑验收。

## 完成内容

- 后端：Flyway `V20261219.1__add_plan_last_report_id.sql`、`TestPlan.lastReportId`、`PlanReportService` 维护 `last_report_id`、`PlanUpdateRequest`/`PlanOverviewResponse`、`TestPlanService.updateInfo/getOverview/pagePlanCases/pageUnassociatedCases`、`CaseDirectoryService.collectDescendantIds`、Mapper 分页查询、`TestPlanController` 新增 4 个接口。
- 前端：新增 `/plans/:id` 详情页（测试计划概览 + 关联测试用例两页签）、列表页精简与行内改名、执行后跳 `/reports/plans?planReportId=...`、计划报告页自动打开与 running 轮询、抽取共享 `ReportDetailDrawer` 并替换用例报告列表与计划报告用例列表的查看报告、移除计划报告用例列表的「查看记录」。
- 测试：新增 `CaseDirectoryServiceTest`（4 个用例）。

## 未验证项

- Flyway 迁移在真实 MySQL 上执行、新增接口 API 实测、前端页面浏览器冒烟：本机 8081/8080 运行的是改动前启动的服务进程，按规范未擅自重启/部署服务，因此未做真实环境联调。
- `npm run build` 在清空 `dist` 阶段被沙箱 safe-delete 超时拦截（非代码错误）；使用 `npx vite build --emptyOutDir false` 已验证完整构建成功。
