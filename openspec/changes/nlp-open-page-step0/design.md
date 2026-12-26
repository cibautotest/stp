# 设计说明：NLP 打开页面步骤 0 与提前截图

## 步骤模型

- 步骤计划构建（`buildStepPlan`）在 NLP 模式下，当存在目标地址 `targetUrl` 或启用登录阶段且存在 `loginUrl` 时，在计划中追加 `{ index: 0, label: '打开页面', phase: 'business' }`。
- 业务步骤编号改为按登录偏移连续递增，不依赖 `steps.length`，因此步骤 0 不会挤占登录步骤 1..k 与业务步骤 k+1.. 的序号；`businessOffset` 语义不变。
- 仅 NLP 模式新增步骤 0；YAML / CODE 模式步骤计划不变。

## 执行与截图时机

- 无登录阶段：`runNlp` 导航 `targetUrl` 前 `start(0)`，`page.goto` 完成后立即 `finish(0, 'success')`（截取当前页面 JPEG 并上报），再创建 Agent 执行第一条 NLP 步骤。
- 有登录阶段且存在 `loginUrl`：`runLoginStage` 导航登录页前 `start(0)`，`goto` 完成后立即 `finish(0)` 截图上报，再执行登录步骤 1..k；后续目标页导航不再重复上报步骤 0。
- 导航抛错时步骤 0 上报 `error` 并继续抛出原错误。
- `StepTracker.start/finish` 放宽序号判断，允许序号 0。

## 平台与前端兼容

- 后端 `ReportStepService.planSteps/finishStep/applySnapshot`、步骤计划/快照请求 DTO、内部步骤与截图接口校验由 `index >= 1` 放宽为 `index >= 0`。
- 步骤落库、截图路径 `{reportId}/0.jpg`、读取排序与“首个 pending 推导 running”均直接复用现有逻辑。
- 前端 `ExecutionStepsPanel` 与 `executionSteps` 工具对序号 0 无特殊过滤；`phase=business` 默认展示在业务步骤列表，轮询到截图后自动选中展示。
