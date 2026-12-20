# Tasks: case-execution-config

- [x] 1. 新增 Flyway 迁移 `V20261217__add_case_execution_config.sql`：`test_cases.execution_config`
- [x] 2. 后端 `TestCase` 实体与 `TestCaseController.update` 支持 `executionConfig`
- [x] 3. 新增 `CaseExecutionConfig` 模型：JSON 解析、默认值、字段规整
- [x] 4. `CaseExecutionService` 合并用例执行配置与显式选项；`ExecutionDispatcher` 支持用例级 `dispatchMode` / 默认用户地址规则
- [x] 5. 前端 `CaseExecutionConfig` 类型、`caseExecutionConfig.ts` 默认值与解析工具
- [x] 6. `ExecuteConfirmDialog` 支持配置模式（执行方式选择 / 保存配置 / 初始值回填）
- [x] 7. 详情页新增「执行配置」入口，点击「执行」直接按配置执行
- [x] 8. 补齐后端与前端单元测试
- [x] 9. 后端全量单测、前端全量单测、前端类型检查与诊断验证
