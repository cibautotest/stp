# 任务清单

- [x] Flyway 迁移 `V20261220__add_report_execution_config.sql`：`reports` / `plan_reports` 新增 `execution_config`
- [x] `Report` / `PlanReport` 实体新增执行配置快照、`caseName`、`executionConfigLegacy`
- [x] `CaseExecutionConfig.toJson` 与 `CaseExecutionService` 执行配置快照组装，经 `DispatchCommand` 写入预创建报告
- [x] 计划用例报告与计划报告创建时写入执行配置快照
- [x] 报告详情接口富化：用例名、历史报告回退当前配置并标记 legacy
- [x] 前端 `ReportOverview.vue` 共享高密度概览组件与 `utils/reportOverview.ts`
- [x] 用例报告详情新增「报告概览」页签并设为默认
- [x] 计划报告「报告概览」替换卡片网格并展示执行配置
- [x] 执行中的用例报告打开详情时默认切换到「执行记录」页签
- [x] 测试计划报告概览移除「查看合并报告」按钮及相关逻辑
- [x] 后端单测更新并通过、后端编译通过、前端 vue-tsc / vitest / 诊断通过
- [ ] 部署后在真实环境执行一次用例 / 计划，确认报告概览展示与执行配置快照（当前本地运行栈在 WSL 中为旧构建，未重启）
