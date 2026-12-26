# 任务清单：planning-vision-model-split

> 进度追踪唯一事实源：实施过程中实时勾选 [x]

## 1. 后端：配置与下发

- [x] 1.1 新增迁移 `V20261223.2__add_ai_vision_model_config.sql`（`ai_config` 加 `vision_base_url`、`vision_api_key`、`vision_model_name`、`vision_model_family` 四个可空列），UTF-8 无 BOM，版本号大于仓库已有最大值 `20261223.1`
- [x] 1.2 `AiConfig` 实体新增四个视觉识别模型字段及长度校验；`AiConfig` GET 对 `visionApiKey` 脱敏
- [x] 1.3 `AiConfigController` 保存逻辑支持视觉组独立配置：null 不改 / 空串清除 / 非空校验 Base URL、密钥（旧值沿用）；两组互不联动；补 `AiConfigControllerTest`
- [x] 1.4 `ExecuteRequest.ExecutionModel` 扩展四个可选 `vision*` 字段（保留四参构造兼容）；`AiConfigService.toExecutionModel` 视觉优先、执行规划未配置时以视觉模型作为基础四项，附视觉四项；补 `AiConfigServiceTest`
- [x] 1.5 `JobQueueService.buildEnv` 映射 `MIDSCENE_PLANNING_MODEL_*` 与 `MIDSCENE_INSIGHT_MODEL_*`（含不完整/未配置保护）；补 `JobQueueServiceTest`

## 2. 执行引擎

- [x] 2.1 `models/test-case.ts`、`api/schemas.ts`、`api/openapi-schemas.ts` 扩展 `executionModel` 视觉字段；`executionModel` 经队列任务/作业文件透传到 `applyExecutionModel`
- [x] 2.2 `core/execution-model.ts` 映射三组槽位环境变量：默认+planning、insight；缺字段/未下发恢复执行端自身配置；更新 `test/execution-model.test.ts` 并跑通（7 条通过）

## 3. 前端

- [x] 3.1 `types/index.ts`、`api/config.ts`、`stores/stats.ts` 扩展视觉识别模型字段（读取脱敏占位、保存 trim）；类型检查通过
- [x] 3.2 `views/config/index.vue` 按"视觉识别模型（优先配置）"在前、"执行规划模型（可选）"在后拆分区块，含提示、脱敏 key 占位与保存前校验；`vue-tsc --noEmit` 通过

## 4. 验证与交付

- [x] 4.1 后端相关单测（`mvn -q -DforkCount=0 -Dtest=AiConfigControllerTest,AiConfigServiceTest,JobQueueServiceTest test` 共 36 条通过）、引擎 `npx tsc`/`npx vitest run`、前端 `vue-tsc --noEmit` 退出码均为 0，记录到 `verification/evidence.md`
- [x] 4.2 按项目完成定义不执行 API/E2E 实测，已在 evidence/report 标注未执行项
- [x] 4.3 按 `verification/test-cases.md` 核对每一项，结论写入 `verification/report.md`

## 5. 后续调整（2026-12-23）

- [x] 5.1 API Key 不再脱敏：GET 明文返回 `apiKey / execApiKey / visionApiKey`，配置页三个 API Key 输入框改为普通文本回填可复制；空白保存仍沿用原 key；补 `AiConfigControllerTest`
- [x] 5.2 修复"视觉定位走规划模型"：Midscene Locate 使用默认槽位，调整为视觉模型写默认+insight 槽位、执行规划模型只写 planning 槽位（引擎 `applyExecutionModel` 与平台节点 `JobQueueService.buildEnv` 同步），补/更新后端与引擎单测
