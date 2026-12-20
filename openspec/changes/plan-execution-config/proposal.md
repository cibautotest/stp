# 测试计划执行配置

## 为什么改

测试计划需要与测试用例一致的执行配置能力；计划执行时如果计划配置了自己的执行参数，应覆盖计划内各用例自己的执行配置，否则沿用各用例自身配置。

## 改什么

- `test_plans` 新增 `execution_config` JSON 列（字段与 `test_cases.execution_config` 一致：dispatchMode/loginMethodId/executionMode/headless/deepLocate/replanningCycleLimit/params）。
- `TestPlan` 实体与接口支持读写/清除 `executionConfig`。
- 计划执行链路（手动计划执行、定时任务执行计划）将计划执行配置传入用例执行服务：计划有配置时整体覆盖用例自己的执行配置；计划无配置时沿用用例自身配置。
- 计划执行前执行方式校验支持按计划配置的 dispatchMode 校验。
- 前端计划列表增加“执行配置 / 清除配置”，复用执行配置弹窗（配置项与用例一致），展示“已配置执行配置”标记。

## 影响范围

后端 `TestPlan`/`TestPlanController`/`CaseExecutionService`/`PlanExecutionService`/`ScheduledTaskTriggerService`/`ExecutionDispatcher`；Flyway `V20261218.1__add_plan_execution_config.sql`；前端计划列表与执行配置弹窗。
