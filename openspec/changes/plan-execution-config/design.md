# 设计说明

- 计划配置存储：`test_plans.execution_config` LONGTEXT，JSON 字段与用例执行配置一致，复用 `CaseExecutionConfig` 解析/默认值规则；额外支持 `environmentId`（计划执行环境）。
- 新增 `PUT /api/platform/plans/{id}/execution-config` 专用接口（避免原计划更新接口的 `@Valid` 全量字段校验导致仅保存配置时报 `name/projectId is required`），传空串/null 清除配置。
- 执行环境规则：计划配置了 `environmentId` 时，计划报告与计划内所有用例执行/报告均使用该环境（覆盖用例自己的执行环境）；计划未配置时沿用各用例自己的执行环境。前端计划执行配置弹窗提供可清空的环境下拉。
- 执行顺序（串行/并行）：计划执行配置支持 `executionConcurrency`（`SERIAL` 默认 / `PARALLEL`）。未配置时默认串行：平台节点作业容器内逐条串行；本地执行机链路随请求下发 `serialGroupKey=batchId`，执行引擎 WorkerPool 按分组键保证同组前一用例执行完才执行下一个。并行时本地取消分组限制（按引擎并发数并行），平台节点作业文件带 `executionConcurrency=PARALLEL`，作业运行器并行执行全部条目。
- 覆盖规则：`CaseExecutionService` 在解析用例配置前先解析计划配置：
  - 计划配置存在（非空合法 JSON）→ 以计划配置（`CaseExecutionConfig.effective(planJson, false)` 补全默认值）作为本次用例执行配置，忽略用例自身 `executionConfig`；
  - 计划配置为空/非法 → 使用用例自身 `executionConfig`（原有行为）。
- 传参链路：`PlanExecutionService.submitPreparedPlanCases` 读取计划配置并传给 `CaseExecutionService.executeWithReport(..., planExecutionConfig)`；定时任务目标为计划时同样传入计划配置。
- 执行方式校验：`ExecutionDispatcher.assertExecutable(userId, projectId, dispatchMode)`，计划有配置时按计划 `dispatchMode` 校验本地执行机地址或平台节点镜像/模型。
- 清除配置：更新计划时传空串，后端将 `execution_config` 置为 NULL，恢复“使用用例自身配置”。
- 前端复用 `ExecuteConfirmDialog`（新增 `configScope='plan'` 文案与展示），计划列表提供“执行配置”“清除配置”和已配置标记。
