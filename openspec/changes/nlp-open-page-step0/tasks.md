# Tasks

## 1. 执行引擎

- [x] 1.1 `step-plan.ts`：新增 `hasOpenPageStep` 与常量；NLP 计划加入步骤 0「打开页面」；修复业务序号按偏移连续编号
- [x] 1.2 `step-tracker.ts`：`start/finish` 支持序号 0
- [x] 1.3 `worker.ts`：构建步骤计划传入 `targetUrl`
- [x] 1.4 `yaml-runner.ts`：登录页/目标页导航完成后立即完成步骤 0 截图；导航失败上报 error

## 2. 平台后端

- [x] 2.1 `ReportStepService`：计划落库、步骤结束、快照对账允许序号 0
- [x] 2.2 `ReportStepPlanRequest`、`ReportStepSnapshotRequest`、`InternalReportStepController`、`ReportController` 序号校验放宽到 0

## 3. 测试

- [x] 3.1 引擎单测：步骤 0 计划（含登录组合）与 `StepTracker` 序号 0 截图
- [x] 3.2 后端单测：步骤 0 计划落库与结束截图保存
- [x] 3.3 前端单测：序号 0 步骤自动选中与锁定查看

## 4. 验证

- [x] 4.1 `execute-service` `npx tsc` 与 vitest 通过
- [x] 4.2 后端 `mvn compile` 与 `ReportStepServiceTest` 通过
- [x] 4.3 前端 `executionSteps.test.ts` 通过
