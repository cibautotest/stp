# 验收用例清单

> 按用户要求本次不做端到端实测，以下清单供用户后续验证；自动化覆盖见各层单元测试。

## 自动化单测

- 后端 `ReportConstantsTest`：报告命名规则、状态归一、终态判定（`backend/platform-service/src/test/java/com/smarttesting/platform/util/ReportConstantsTest.java`）
- 后端 `ExecutionReportServiceTest`：预创建报告字段、started 流转、终态幂等、取消态保护（`backend/platform-service/src/test/java/com/smarttesting/platform/service/ExecutionReportServiceTest.java`）
- 前端 `reportStatus.test.ts`：状态文案/标签/终态判定/耗时与成功率格式化（`frontend/src/utils/reportStatus.test.ts`）
- 执行引擎 `report-id.test.ts`：reportId 队列透传与作业文件校验（`execute-service/test/report-id.test.ts`）

## 手动验收步骤（待用户执行）

1. 启动后执行迁移，确认 `reports` 新列与 `plan_reports` 表存在。
2. 单条执行用例：观察报告从 `starting → running → success/error`，列表展示执行人/环境/方式/创建/结束/耗时/状态。
3. 手动批量执行：观察 BATCH 合并报告行与每条用例报告行均在测试用例报告列表展示。
4. 测试计划执行：观察计划报告与全部用例报告（初始 `pending`）创建；执行中/完成后状态与计数正确；详情抽屉两个页签正常；计划内用例报告不出现在测试用例报告列表。
5. 停止执行运行中的测试计划：计划报告与未终态用例报告变 `cancel`；取消态计划报告可删除并级联删除用例报告。
6. 用例报告按环境/执行人/执行方式/状态筛选；改名；仅终态可删；计划内用例报告不可单删。
7. 定时任务（含立即执行）：执行方式显示“定时任务”，执行人为任务负责人。
8. 回归根因分析/接口记录/原生报告查看不受影响。
