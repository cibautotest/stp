# Tasks

## 1. 数据层与后端

- [x] 1.1 Flyway `V20261219__report_execution_steps.sql`：`report_step` 表 + `test_cases.last_report_id`
- [x] 1.2 `ReportStep` 实体、`ReportStepMapper`、`TestCase.lastReportId` + Mapper 更新方法
- [x] 1.3 `ReportStepService`：计划落库、步结束（状态+截图）、快照对账、读取推导 running、截图路径、取消标记、删除清理
- [x] 1.4 `InternalReportStepController`：内部 plan/finish/snapshot 接口（令牌校验）
- [x] 1.5 `ReportController`：步骤列表、截图读取、报告取消接口（项目权限）
- [x] 1.6 `ReportCancelService`：节点作业取消 + 本地执行机转发取消 + 报告/步骤即时收敛
- [x] 1.7 用例最近报告：`prepareReport` 写 `last_report_id`；用例详情/列表返回 `lastReportStatus`；报告删除清理步骤与截图
- [x] 1.8 后端单元测试（步骤推导/权限/取消分发/最近报告条件等纯逻辑）

## 2. 执行引擎

- [x] 2.1 `step-plan.ts`：NLP/YAML/CODE/登录步骤计划构建与 CODE 行号解析
- [x] 2.2 `step-reporter.ts` + `step-tracker.ts`：HTTP 上报、重试、截图、快照
- [x] 2.3 Worker：注册取消控制器、构建/上报计划、注入步骤上下文、终态快照、取消收尾
- [x] 2.4 YamlRunner：登录逐步执行、NLP 逐行上报、YAML 逐 task 执行上报、abort 关闭浏览器
- [x] 2.5 CodeRunner：stp/page 调用插桩按代码行上报、登录步骤接入、abort 关闭浏览器
- [x] 2.6 引擎单元测试（步骤计划、上报协议、行号解析）

## 3. 前端

- [x] 3.1 API 与类型：步骤查询/截图、报告取消、用例 lastReportId/lastReportStatus
- [x] 3.2 `ExecutionStepsPanel.vue`：1s 轮询、左侧步骤与登录折叠、右侧截图/锁定/实时、失败选首错
- [x] 3.3 报告详情「执行记录」页签（BATCH 隐藏）
- [x] 3.4 计划报告用例行「查看记录」+ 抽屉
- [x] 3.5 用例列表：移除执行按钮、新增「查看测试记录」+ 抽屉
- [x] 3.6 用例详情：按 lastReportId 状态恢复、停止按钮、执行后自动打开抽屉一次、查看记录入口

## 4. 构建与验证

- [x] 4.1 后端 `mvn -q -pl platform-service -am compile` 与新增单测通过
- [x] 4.2 引擎 `npx tsc` 与 vitest 单测通过
- [x] 4.3 前端改动文件 lint 零错误与前端单测通过
- [x] 4.4 归档验证证据（端到端联调由用户自行执行）
- [x] 4.5 用例详情执行记录顶部展示所属报告名称 + 点击跳转报告详情（后端 `/reports/{id}/detail` + 报告页 `reportId` 查询参数自动打开）
- [x] 4.6 「回到实时」移至步骤列表顶部并突出显示
- [x] 4.7 移除旧执行日志：前端 `ExecutionTerminal`/`useExecutionRunLog`/`executionLog` 及列表/详情引用；后端执行引擎 SSE/WS 进度端点、网关 `/sse/**` 与 Vite `/sse` 代理
