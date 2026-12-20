# 验收用例：managed-node-scheduling

> 单测代码位置：后端 `platform-service/src/test/java/com/smarttesting/platform/service/`（`ExecutionDispatcherTest`、`JobQueueServiceTest`、`ExecutionJobStateServiceTest`、`ExecutionReconcilerTest`、`BatchFinalizationServiceTest`、`EngineImageServiceTest`、`ExecutionCallbackLedgerTest`）；前端 `frontend/src/utils/`（`execution-status.test.ts`、`executionPolling.test.ts`）；执行引擎 `execute-service/test/`（`merge-report-name.test.ts`、`orchestrator-report-name.test.ts`，A10 修复的回归测试）。
>
> 验收结果见 `report.md`，证据见 `evidence.md`（2026-12-14：U1–U10、A1–A12 全部通过）。

## 单元测试（red-green）

| 编号 | 用例 | 预期 | 覆盖点 |
|---|---|---|---|
| U1 | 执行方式判定：有个人地址 / 项目本地 / 项目平台 | 本地 / 本地 / 平台 | `ExecutionDispatcher` |
| U2 | 平台链路提交 | 预生成 ID、强制无头、执行模型回退、写 `PENDING` 账本与作业项、算出最大运行时长 | `ExecutionDispatcher` |
| U3 | 未封口的批量作业 | 不被领取 | `JobQueueService` |
| U4 | 领取：有空位且版本匹配 / 版本不匹配 / 节点已禁用 | 派发 / 不派发 / 不派发 | `JobQueueService` |
| U5 | 展示状态与排队位次的四种情形 | 与 design D6 的映射表一致 | 状态查询服务 |
| U6 | 回调落账：首次 / 重复 | 写入 / 不回退 | `ExecutionCallbackController` |
| U7 | 对账：失联 / 丢失 / 派发未启动 / 取消 | 置失败 / 置失败 / 回队列 / 下发取消 | `ExecutionReconciler` |
| U8 | 批次收尾：可收尾 / 有未完成 / 重复触发 | 收尾 / 不收尾 / 只一次 | `BatchFinalizationService` |
| U9 | 发布新版本后查看已入队作业 | 版本不变 | `EngineImageService` |
| U10 | 前端状态文案映射 | 四种状态与三种等待原因文案正确 | 前端纯函数 |

## 接口与端到端验收

| 编号 | 步骤 | 预期 |
|---|---|---|
| A1 | 发布镜像、创建节点并接入，在平台节点项目下执行单条用例 | 接口立即返回执行 ID；状态先显示排队与位次，再显示运行中，最后成功并能看到报告 |
| A2 | A1 执行期间检索平台访问日志 | 没有任何请求发往节点 |
| A3 | 停掉全部节点后执行用例 | 作业保持排队，原因显示"等待可用执行节点"，恢复节点后自动执行 |
| A4 | 执行一个 3 条用例的计划 | 同一容器内串行执行，生成合并报告，计划结果更新 |
| A5 | A4 执行期间重启平台 | 收尾仍完成，合并报告与计划结果正确 |
| A6 | 作业运行中停止 agent | 60 秒后作业与用例变为失败（节点失联）；恢复 agent 后容器被清理 |
| A7 | 取消一个排队中的作业、一个运行中的作业 | 前者立即全部已取消；后者在节点确认后未完成用例全部已取消 |
| A8 | 修改登录方式后再次执行（平台节点） | 登录缓存重新生成并回传，状态变为已缓存 |
| A9 | 配置了个人执行机地址的用户在平台节点项目下执行 | 走本地执行机 |
| A10 | 本地执行机项目回归：单条、批量、计划 | 行为与变更前一致，批量合并报告正常 |
| A11 | 在 AI 配置页请求有头模式后于平台节点执行 | 实际以无头执行，项目设置页有明确说明 |
| A12 | 单条用例排队 6 分钟后才开始执行 | 前端轮询不中断，最终拿到结果 |
