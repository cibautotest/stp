# 执行记录（步骤级进度与截图回看）验证报告

## 结论

代码实现完成，后端/执行引擎/前端均通过编译与打包，新增及关联单元测试全部通过。按用户要求未执行端到端联调，真实浏览器执行、平台节点停止、数据库迁移等由用户自行验证。

## 交付内容

### 数据库（Flyway）

- `backend/platform-service/src/main/resources/sql/V20261219__report_execution_steps.sql`
  - 新表 `report_step`（`report_id + step_index` 唯一键；状态、耗时、错误、阶段、截图路径与更新时间）
  - `test_cases.last_report_id`

### 执行引擎（execute-service）

- 新增 `src/core/step-plan.ts`：NLP 行 / YAML task name / CODE 动作代码行 / 登录流程步骤计划；CODE 调用栈行号解析与截断。
- 新增 `src/core/step-reporter.ts`、`src/core/step-tracker.ts`：HTTP 内部接口上报（计划 / 单步结束+截图 / 终态快照），10s 超时、失败重试 2 次、不阻塞执行；无 `reportId`（调试）自动 no-op。
- `worker.ts`：注册 `AbortController`、构建并上报计划、注入步骤上下文、终态快照、finally 移除取消控制器。
- `yaml-runner.ts`：登录阶段按 flow 逐步执行上报；NLP 逐行上报；YAML 改为按 task 逐个执行上报（保留自定义步骤分段与跨 task 下载状态）；abort 关闭浏览器。
- `code-runner.ts`：包装 `stp` 与脚本直接使用的 `page` 调用，按源码行号映射步骤并在成功/失败后截图上报；登录步骤接入。
- `cancel-manager.ts`：新增 `signalOf`；`cancel` 不再提前删除控制器，保证 `isCancelled` 正确判定取消态。

### 平台后端（platform-service）

- `ReportStepService` + `ReportStepMapper`/`ReportStep`：计划落库、步骤完成（JPEG 截图落盘 `./data/report-steps/{reportId}/{index}.jpg`、5MB 限制、非法 base64 降级忽略截图）、快照对账、读取推导 running、取消置当前步骤 error、删除报告清理步骤与截图目录。
- `InternalReportStepController`：`POST /internal/reports/{reportId}/steps/plan`、`/{index}/finish`、`/snapshot`，`X-Report-Upload-Token` 校验。
- `ReportController` 新增：`GET /reports/{id}/steps`、`GET /reports/{id}/steps/{index}/screenshot`、`POST /reports/{id}/cancel`（登录态 + 报告项目权限）。
- `ReportCancelService`：按 `execution_record` 分发——平台节点 `ExecutionJobStateService.cancel`，本地执行机转发引擎取消；成功后收敛报告 `cancel` 与当前步骤 error。
- 最近报告：`ExecutionDispatcher.prepareReport` 在“新创建报告且 `planReportId == null`”时写 `test_cases.last_report_id`（单条/创建即执行/批量/定时批量；测试计划与调试不写）；`TestCaseService.fillLastReportStatus` 补充 `lastReportStatus`；用例列表/详情接口返回；单条执行与创建即执行响应增加 `reportId`。
- `ExecutionCallbackController` 无需改动；`PlanReportService.cancel` 对取消的用例报告同步标记当前步骤 error；`ReportService.deleteReport` 清理步骤与截图。

### 前端（frontend）

- 新增 `src/components/detail/ExecutionStepsPanel.vue`：非终态每 1s 轮询；登录阶段默认折叠；左侧步骤状态/耗时/错误、自动滚动；右侧截图实时跟随、点击已完成步骤锁定、回到实时、失败默认首错、历史空状态。
- 新增 `src/utils/executionSteps.ts` 及单测。
- 报告详情新增「执行记录」页签（BATCH 合并报告不显示）；计划报告用例行新增「查看记录」抽屉，概览运行中新增「停止执行」；用例列表移除「执行」按钮、按 `lastReportId` 显示「查看测试记录」抽屉；用例详情按 `lastReportStatus` 恢复执行中，新增「停止」与「查看测试记录」，提交成功自动打开抽屉一次。

## 后续优化（已实施）

- 用例详情执行记录抽屉顶部显示「所属测试报告」及报告名称（步骤接口返回 `reportName`），点击跳转 `/reports/cases?reportId=...`，报告页自动拉取 `/reports/{id}/detail` 并打开详情抽屉。
- 「回到实时」改为步骤列表顶部的吸顶提示条 + 主按钮。
- 移除旧执行日志：前端删除 `ExecutionTerminal.vue`、`useExecutionRunLog.ts`、`executionLog.ts` 及测试，用例列表与详情页移除日志组件与日志状态逻辑（详情执行状态改由报告步骤接口轮询驱动）；后端删除执行引擎 `sse-manager`/`ws-manager` 与 SSE/WS 端点注册、网关 `/sse/**` 路由与 Vite `/sse` 代理。执行引擎内部 `progressBus` 保留用于同步执行等待与内部进度事件（无对外日志通道）。

## 已知事项 / 后续动作

1. **部署**：需应用 Flyway 新脚本、替换 platform-service jar、前端 dist；因 `execute-service/src` 有改动，按项目规则需重建并发布执行引擎镜像（纳管节点容器使用新镜像才会产生步骤数据；旧镜像兼容不报步骤）。
2. **端到端验证**：按 `verification/test-cases.md` 第二节由用户执行；重点观察登录阶段分步执行后 Midscene 原生报告是否完整、YAML 逐 task 执行后原生报告完整性、平台节点停止与本地执行机停止行为。
3. **截图存储**：本地磁盘单实例方案（与现有报告归档一致），多实例需改共享存储。
4. **单测修复**：全量后端单测 481 项通过（曾因 `CreateAndExecutePageDataTest` 未 Mock 新增依赖 `ExecutionReportService` 报 2 项 NPE，已补齐 Mock）。`tests/logger.test.ts` 4 项失败为历史遗留（源码未导出 `pruneOldLogs`），与本次改动无关。
5. **前端构建**：沙箱下 `npm run build` 清空 dist 触发 safe-delete 超时，已用 `npx vite build --emptyOutDir false` 验证构建通过；建议用户本机再执行一次 `npm run build`。
