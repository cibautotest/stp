# 任务清单：execution-model-config

> 进度追踪唯一事实源：实施过程中实时勾选 [x]

## 1. 后端：配置与下发

- [ ] 1.1 新增迁移 `V20261127__split_ai_execution_model.sql`（`ai_config` 加 `exec_base_url`、`exec_api_key`、`exec_model_name`、`exec_model_family` 四个可空列），确认无 BOM 并在本地库执行成功
- [ ] 1.2 `AiConfig` 实体新增四个执行模型字段及长度校验，`cd backend; mvn -q -pl platform-service -am compile -DskipTests` 退出码 0
- [ ] 1.3 `AiConfigService` 新增 `resolveExecutionModel()`（未配置返回 null）；先写失败用例再实现
- [ ] 1.4 `AiConfigController`：GET 对 `execApiKey` 脱敏；保存遵循"null 不改 / 空串清除 / 缺密钥返回 400"；单测覆盖四种情形
- [ ] 1.5 `ExecuteRequest` 新增嵌套 `ExecutionModel`（`@Valid`）；`CaseExecutionService.buildExecuteRequest`、`CreateAndExecuteService`、`ExecutionService` 三处调用 `resolveExecutionModel()` 填入；单测断言已配置时带、未配置时不带

## 2. 执行引擎

- [ ] 2.1 请求字段四层同步：`models/test-case.ts` 的 `TestCaseInput.executionModel` → `api/schemas.ts` → `api/openapi-schemas.ts` → `queue/interface.ts` → `core/orchestrator.ts` 两处 enqueue → `core/worker.ts`；`cd execute-service; npx tsc` 退出码 0
- [ ] 2.2 新增 `applyExecutionModel(model?)` 并在 `Worker.execute` 开头调用；Vitest 覆盖"写入四个变量 / 缺字段不写 / 无值不改动"，`npx vitest run` 全部通过

## 3. 前端

- [ ] 3.1 `types/index.ts`、`api/config.ts`、`stores/stats.ts` 扩展执行模型字段，`read_lints` 零错误
- [ ] 3.2 `views/config/index.vue` 新增"执行模型（可选）"区块：四个输入项、家族下拉可手填、视觉模型提示、留空即不下发；`npm run build` 通过且 `read_lints` 零错误

## 4. 验证与交付

- [ ] 4.1 后端 `mvn compile`、引擎 `npx tsc` 与 `npm run build`、前端 `npm run build` 退出码均为 0，记录到 `verification/evidence.md`
- [ ] 4.2 API 实测：保存执行模型后 `GET /config` 返回脱敏密钥；只改模型名时密钥不变；模型名传空串后四个字段清空；缺密钥返回 400
- [ ] 4.3 API 实测：配置执行模型后触发执行，引擎日志显示 Midscene 使用下发的模型；清除配置后执行请求不含 `executionModel`
- [ ] 4.4 按 `verification/test-cases.md` 跑完全部验收用例，结论写入 `verification/report.md`
