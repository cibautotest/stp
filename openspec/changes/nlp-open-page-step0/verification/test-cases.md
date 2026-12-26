# 验收用例清单

| 用例 | 覆盖点 | 代码位置 / 验证方式 |
|---|---|---|
| NLP + 目标地址生成步骤 0 | 步骤 0 在最前，业务步骤仍从 1 开始 | `execute-service/test/step-execution.test.ts` |
| NLP + 登录阶段 + 目标地址生成步骤 0 | 步骤 0、登录 1..k、业务 k+1 连续编号 | `execute-service/test/step-execution.test.ts` |
| YAML 不生成步骤 0 | 仅 NLP 生效 | `execute-service/test/step-execution.test.ts`（`hasOpenPageStep`） |
| 步骤 0 截图上报 | `StepTracker.start/finish(0)` 计时与 JPEG 上报 | `execute-service/test/step-execution.test.ts` |
| 平台序号 0 落库与截图 | 步骤计划、步骤结束、`{reportId}/0.jpg` 保存 | `ReportStepServiceTest.allowsStepIndexZero` |
| 前端序号 0 自动选中与锁定 | `pickAutoStepIndex` / `resolveDisplayStep` 支持 0 | `frontend/src/utils/executionSteps.test.ts` |
| 导航时机 | 登录页/目标页 `goto` 后、第一步前完成步骤 0；失败上报 error | `execute-service/src/core/yaml-runner.ts`（人工走查） |
