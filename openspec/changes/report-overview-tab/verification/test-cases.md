# 验收用例清单

| 编号 | 场景 | 步骤 / 输入 | 预期结果 |
|---|---|---|---|
| U1 | 执行配置快照（用例） | 以已保存配置（LOCAL / NLP / 有头 / 深度定位 / 重规划 7 / 参数 a=v）执行用例 | `DispatchCommand.executionConfig` 含上述生效值并被写入预创建报告 |
| U2 | 执行配置快照（计划覆盖） | 计划配置 LOCAL / YAML / 无头 / 关闭深度定位 / 重规划 9 执行计划用例 | 报告快照以计划配置为准，含 `executionConcurrency=SERIAL` |
| U3 | 预创建报告落库 | 调用 `ExecutionReportService.createCaseReport(..., executionConfig)` | 报告记录保存 `executionConfig` |
| U4 | 计划准备写入快照 | 计划有配置 / 无配置准备计划执行 | 用例报告分别记录计划配置 / 用例自身配置；计划报告记录计划配置 |
| U5 | 报告详情富化 | 打开历史报告（快照为空）与新建报告详情 | 补 `caseName`；历史报告回退用例当前执行配置并置 `executionConfigLegacy=true` |
| U6 | 用例报告概览页签 | 打开测试用例报告 → 查看报告 | 默认进入「报告概览」，顶部状态/耗时/起止时间，两栏基本信息与执行配置，无卡片框 |
| U7 | 计划报告概览 | 打开测试计划报告 | 默认「报告概览」：摘要计数 + 比例条、基本信息、执行配置（或无配置提示），无旧 overview-item 卡片 |
| U8 | 执行配置展示工具 | `buildExecutionConfigItems` 解析快照、登录账户、参数覆盖、执行顺序 | 单项与参数测试通过（`frontend/src/utils/reportOverview.test.ts`） |

单元测试代码位置：
- 后端：`backend/platform-service/src/test/java/com/smarttesting/platform/service/{CaseExecutionConfigExecutionTest,ExecutionReportServiceTest,PlanExecutionConfigTest}.java`
- 前端：`frontend/src/utils/reportOverview.test.ts`
