# 设计说明：执行记录（步骤级进度与截图回看）

## 步骤模型

- 步骤清单由执行引擎在开始执行时一次性生成并上报 `POST /internal/reports/{reportId}/steps/plan`，平台落库为 `pending`。
- 步骤粒度：
  - NLP：实际执行文本按非空行（`stripDynamicTag` 后）每行一步；
  - YAML：按 `tasks[].name` 每个 task 一步，执行改为逐 task 调用 `runYaml` 以便逐任务截图；
  - CODE：脚本中动作调用行（`stp.*(...)`、`page.waitForTimeout(...)`、`page.keyboard.*(...)`）每行一步；运行时通过调用栈行号映射回步骤序号，循环重复执行同一行时覆盖该步骤状态与截图；
  - 登录阶段：`phase=login`，作为前置步骤计入序号 1..k，前端默认折叠；业务步骤从 k+1 开始。
- 状态：数据库仅存 `pending/success/error`；读取时若报告非终态，将第一条 `pending` 推导为 `running`。取消时当前步骤置 `error`（用户已取消），其余保持 `pending`。
- 耗时：引擎记录每步开始/结束间隔随完成事件上报；平台不依赖步开始事件。

## 上报协议（HTTP + X-Report-Upload-Token）

- `POST /api/platform/internal/reports/{reportId}/steps/plan`：`{ executionId, steps:[{index,label,phase}] }`
- `POST /api/platform/internal/reports/{reportId}/steps/{index}/finish`：`{ executionId, status, durationMs?, errorMessage?, screenshot?(jpeg base64) }`
- `POST /api/platform/internal/reports/{reportId}/steps/snapshot`：`{ executionId, steps:[{index,status,durationMs?,errorMessage?}] }` 终态兜底对账
- 截图落盘 `./data/report-steps/{reportId}/{index}.jpg`（配置 `reports.steps-directory`），元数据存 `report_step`（唯一键 `report_id + step_index`）。
- 引擎上报 best-effort：单请求 10s 超时、失败重试 2 次后告警丢弃；单步上报 await 完成后再进入下一步。
- 对外查询：`GET /api/platform/reports/{id}/steps` 返回报告状态 + 步骤元数据 + 截图 URL（带 `v=screenshotUpdatedAt`）；`GET /api/platform/reports/{id}/steps/{index}/screenshot` 返回 JPEG。
- 鉴权：内部接口校验 `X-Report-Upload-Token`；查询/截图/停止走登录态 + 报告项目权限。

## 取消

- 统一入口 `POST /api/platform/reports/{reportId}/cancel`：读取报告关联 `execution_record`。
  - `job_id` 非空：调用 `ExecutionJobStateService.cancel(jobId)`（节点心跳下发杀容器）。
  - 本地执行机：调用引擎 `POST /execute/{executionId}/cancel`。
  - 成功后立即置报告 `cancel`、当前未完成步骤 `error（用户已取消）`；引擎侧最终回调 `cancelled` 幂等收敛。
- 引擎取消修复：Worker 执行前注册 `AbortController`，执行器监听 abort 关闭浏览器打断在飞步骤，并在步骤间检查取消；Worker 在终态判断取消后再移除控制器。

## 用例状态与最近报告

- `test_cases.last_report_id`：在 `ExecutionDispatcher.prepareReport` 预创建报告时写入，条件为“新创建报告且 `planReportId == null`”（涵盖单条/创建即执行/批量/定时批量，排除测试计划与调试）。
- 用例详情/列表接口补充瞬态字段 `lastReportStatus`（按 `last_report_id` 查询报告状态；支持为前端初始化执行中判定）。
- 前端：`lastReportStatus` 非终态即视为执行中；执行中展示「执行中」+「停止」+「查看测试记录」；有 `lastReportId` 即展示「查看测试记录」。用例列表移除「执行」「停止」按钮。

## 前端面板

- `ExecutionStepsPanel.vue` 接收 `reportId`：报告非终态时每 1s 轮询 `GET /reports/{id}/steps`，终态后拉取一次停止；完成后加载一次。
- 左侧步骤：登录阶段折叠分组、状态图标/标签、耗时；自动滚动到当前步。
- 右侧截图：默认跟随最新已完成步骤；点击已完成步骤锁定并显示「回到实时」；失败报告结束后默认选中第一个 error 步骤；未完成步骤不可点击。
- 报告详情新增「执行记录」页签（BATCH 合并报告不显示）；计划报告用例行新增「查看记录」；用例列表与详情页抽屉复用同一面板。
- 用例详情点击执行成功后自动打开一次执行记录抽屉，关闭不重复弹出，任务继续后台执行。
