# NLP 执行记录：打开页面作为步骤 0 并提前截图

## 为什么改

自然语言（NLP）模式执行时，打开目标页面发生在业务步骤之前但不计入执行记录；步骤截图只在每步结束时采集，导致执行记录面板在第一个步骤完成前没有任何截图，用户只能等待。

## 改什么

1. NLP 模式存在页面导航（目标地址或登录地址）时，步骤计划新增序号 0、文案「打开页面」的业务步骤（`phase=business`），不改变登录步骤 1..k 与业务步骤 k+1.. 的既有编号。
2. 页面打开完成后立即对步骤 0 截图并上报，随后才执行第一个步骤（登录步骤或业务步骤）。
3. 后端步骤计划、步骤结束、快照对账与截图接口放开序号 0；步骤列表默认包含该步骤，前端沿用现有自动选中/锁定逻辑即可直接展示截图。

## 影响范围

- `execute-service/src/core/step-plan.ts`、`step-tracker.ts`、`worker.ts`、`yaml-runner.ts`
- `backend/platform-service`：`ReportStepService`、`ReportStepPlanRequest`、`ReportStepSnapshotRequest`、`InternalReportStepController`、`ReportController`
- 单测：`execute-service/test/step-execution.test.ts`、`ReportStepServiceTest.java`、`frontend/src/utils/executionSteps.test.ts`
- 部署：platform-service jar、execute-service dist 与执行镜像（有引擎运行时代码改动）
