# 验证证据

## 后端

| 检查 | 命令 | 结果 |
|---|---|---|
| 编译 | `cd backend; mvn -q -pl platform-service -am compile -DskipTests` | `COMPILE_EXIT=0` |
| 单测 | `cd backend; mvn -q -pl platform-service "-Dtest=CaseDirectoryServiceTest" "-Dsurefire.failIfNoSpecifiedTests=false" test` | 退出码 0；`target/surefire-reports/com.smarttesting.platform.service.CaseDirectoryServiceTest.txt`：`Tests run: 4, Failures: 0, Errors: 0, Skipped: 0`（运行环境另打印了沙箱拦截 WMIC 的提示，不影响测试结果与报告生成） |

新增/改动后端文件：
- `src/main/resources/sql/V20261219.1__add_plan_last_report_id.sql`（UTF-8 无 BOM，首字节 `2d 2d 20`）
- `entity/TestPlan.java`、`model/PlanUpdateRequest.java`、`model/PlanOverviewResponse.java`
- `mapper/TestPlanCaseMapper.java`、`mapper/TestCaseMapper.java`
- `service/CaseDirectoryService.java`、`service/TestPlanService.java`、`service/PlanReportService.java`
- `controller/TestPlanController.java`
- `src/test/java/com/smarttesting/platform/service/CaseDirectoryServiceTest.java`

## 前端

| 检查 | 命令 | 结果 |
|---|---|---|
| 类型检查 | `cd frontend; npm run type-check` | 退出码 0（vue-tsc 无错误） |
| 单测 | `cd frontend; npm test` | 27 个测试文件、280 个测试全部通过 |
| 构建 | `cd frontend; npx vite build --emptyOutDir false` | `✓ built in 29.34s`，产出 `dist/assets/ReportDetailDrawer-9wlDACdb.js` 等 |
| 默认构建脚本 | `cd frontend; npm run build` | Vue 模板/TS 编译与打包转换通过（2429 modules transformed），在清空旧 `dist` 时被沙箱 safe-delete 超时拦截（`ETIMEDOUT`），非代码问题；改用上面的不清空输出目录命令验证通过 |

新增/改动前端文件：
- `src/views/plans/detail.vue`（新增）
- `src/components/reports/ReportDetailDrawer.vue`（新增，自 `views/reports/index.vue` 抽取）
- `src/views/plans/index.vue`、`src/views/reports/plans.vue`、`src/views/reports/index.vue`
- `src/api/plans.ts`、`src/stores/plans.ts`、`src/router/index.ts`

## 未验证项（如实记录）

- 真实环境 API 实测（`PATCH /plans/{id}`、`GET /plans/{id}/overview`、`GET /plans/{id}/cases/paged`、`GET /plans/{id}/cases/unassociated`、计划执行返回 `planReportId` 跳转）未执行：本地 8081/8080 为改动前启动的进程，未擅自重启服务。
- Flyway 迁移在 MySQL 上的实际执行未观察。
- 浏览器端到端页面冒烟（两页签交互、弹窗关联、执行跳转与轮询、共享报告抽屉）未执行。
