# Tasks: step-context-config

- [x] 1. 新增 Flyway 迁移 `V20261221__add_case_step_contexts.sql`（`test_cases.step_contexts`）
- [x] 2. 后端 `util/StepContexts.java`：解析/校验/规范序列化/行匹配迁移（+ 单测 `StepContextsTest` 10 项）
- [x] 3. 后端 `TestCase` 实体新增 `stepContexts` 字段
- [x] 4. 后端 `TestCaseController` 创建/更新校验与迁移语义（+ 单测 `TestCaseControllerStepContextsTest` 8 项）
- [x] 5. 后端 `NlpStandardizationService.standardizeWithContexts` 保护带 context 的行并重算索引；批量标准化接入（+ 单测 3 项）
- [x] 6. 后端 `refreshVariableRefs` 纳入 stepContexts 值；`ExecuteRequest` / `DebugExecuteRequest` / `CaseExecutionService` / `DebugExecutionService` 下发与占位符扫描渲染
- [x] 7. 后端 `NlpRequest` + `YamlGeneratorService` / 控制器接入 `stepContexts`，生成提示词注入 context 规则（+ 单测 2 项）
- [x] 8. 执行引擎：`core/step-contexts.ts`、`TestCaseInput` / `QueueTask` / schema / `toQueueTask` / `worker` 四层同步、`renderTaskInput` 渲染上下文、`runNlp` 逐行 `aiAct` context（+ 单测 8 项）
- [x] 9. 前端：`stepContexts.ts` 纯工具与单测 18 项；`BubbleStep.context` / `sourceIndex`、`stepsFromText` 迁移
- [x] 10. 前端：`StepBubbles` 步骤上下文入口/编辑/只读展示；创建页步骤气泡入口；详情页保存与 dirty；优化工作台 sourceIndex 回挂；参数化工作台只读展示；流式 YAML 生成携带 context
- [x] 11. 验证：后端 compile + 全量单测；引擎 `tsc` + 单测（预存 logger 测试失败与本次无关）+ build；前端 `vue-tsc` + 全量单测 + build + ReadLints
- [ ] 12. 部署后实测：执行 Flyway 迁移后的真实 API 冒烟 + NLP 执行链路 context 生效验证（当前本地运行中服务未重启为新代码，未实测）
