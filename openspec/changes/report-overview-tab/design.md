# Design: 报告概览页签与执行配置展示

## 1. 数据模型

- Flyway `V20261220__add_report_execution_config.sql`：
  - `reports.execution_config LONGTEXT NULL`：本次执行生效的执行配置快照 JSON；
  - `plan_reports.execution_config LONGTEXT NULL`：本次计划执行配置快照 JSON（空 = 未配置，沿用各用例自身配置）。
- 字段结构与 `CaseExecutionConfig` 一致：`dispatchMode / loginMethodId / executionMode / headless / deepLocate / replanningCycleLimit / params / environmentId / executionConcurrency`。

## 2. 快照写入链路

- 单条 / 创建即执行 / 批量用例：`CaseExecutionService.executeInternal` 组装 `buildExecutionConfigSnapshot`（已保存配置为底，覆盖本次实际生效的显式参数、环境与解析后的登录账户；平台节点执行固定 headless=true），经 `DispatchCommand.executionConfig(...)` 传给 `ExecutionDispatcher.prepareReport` → `ExecutionReportService.createCaseReport(..., executionConfig)`。
- 测试计划用例报告：`PlanExecutionService.preparePlanExecution` 按“计划配置优先，否则用例自身配置”写入每个预创建用例报告。
- 计划报告：`PlanReportService.createPlanReport` 写入计划配置 JSON（空白或非法 JSON 记 null）。

## 3. 详情接口富化

- `ReportService.enrichDetail`：补环境名 / 执行人名、关联用例名 `caseName`；快照为空时回退取用例当前 `executionConfig` 并置 `executionConfigLegacy=true`。
- `PlanReportService.getDetail`：快照为空时回退取计划当前 `executionConfig` 并置 `executionConfigLegacy=true`。
- `ReportController` 的 `/{caseId}`、`/{id}/detail` 改用 `enrichDetail`。

## 4. 前端布局

- 参考典型测试报告概览（结果摘要条 + 分节 definition list），所有信息用细分割线而非卡片边框：
  - 顶部摘要：用例报告为状态 + 耗时 + 起止时间；计划报告为状态 + 成功率 + 各状态计数 + 成功/失败/取消/未完成比例条。
  - 下方两栏分节：左侧「基本信息」2 列键值网格，右侧「执行配置」2 列键值网格；长字段（目标地址、参数覆盖）跨整行。
- 共享组件 `ReportOverview.vue` + 纯函数 `utils/reportOverview.ts`（`parseReportExecutionConfig` / `buildExecutionConfigItems` / 标签翻译），登录账户名通过 `getLoginMethods(projectId)` 解析。
- `ReportDetailDrawer` 新增 `overview` 页签并作为默认；打开时调用 `getReportDetail` 拉取富化后的详情。计划报告概览复用同一组件与工具函数，并保留查看合并报告 / 停止执行操作区。
