# 任务清单

- [x] Flyway 迁移 `V20261218.1__add_plan_execution_config.sql`
- [x] `TestPlan` 实体新增 `executionConfig` 并支持更新/清除
- [x] `CaseExecutionService` 支持计划执行配置覆盖用例配置
- [x] `PlanExecutionService` 与 `ScheduledTaskTriggerService` 传入计划执行配置
- [x] `ExecutionDispatcher` 支持按计划配置的执行方式校验
- [x] 前端计划列表执行配置弹窗、清除配置与已配置标记
- [x] 执行环境配置：计划配置可设置/清除执行环境，计划有环境时覆盖用例环境，否则沿用用例环境
- [x] 专用计划执行配置保存接口，修复仅保存配置时的必填校验报错
- [x] 串行/并行执行顺序配置：无配置默认串行（上一个执行完才执行下一个），执行引擎支持分组串行与作业并行
- [x] 测试计划报告改名改为名称旁淡化编辑控件内联修改
- [x] 后端单测补充与编译/单测验证
- [ ] 端到端验收（由用户自行执行）
