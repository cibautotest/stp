# Proposal: 参数设置区分执行规划模型与视觉识别模型

## 背景 (Why)

Midscene 1.12.2 支持三组模型槽位：默认模型（`MIDSCENE_MODEL_*`，必需的基础配置）、规划模型（`MIDSCENE_PLANNING_MODEL_*`，任务/动作规划）与视觉识别模型（`MIDSCENE_INSIGHT_MODEL_*`，元素定位与视觉理解）。某一槽位未单独配置模型名时，Midscene 自动回退到默认模型。

平台此前的"执行模型"只有一组配置（`exec_*`），同时承担规划与视觉识别；实际使用中视觉识别模型通常是首要配置，而执行规划模型可能另行选择能力更强的模型，需要分开配置并支持只配视觉模型。

## 变更内容 (What Changes)

- 以视觉识别模型为优先配置项：`ai_config` 新增一组可空的"视觉识别模型"字段：`vision_base_url`、`vision_api_key`、`vision_model_name`、`vision_model_family`，可独立配置，不依赖执行规划模型。
- 既有 `exec_*` 语义明确为"执行规划模型"（可选覆盖），按 Midscene 实际槽位语义映射：
  - 视觉模型写入默认槽位 `MIDSCENE_MODEL_*` 与 `MIDSCENE_INSIGHT_MODEL_*`：Midscene 的 Locate 视觉定位使用默认槽位，aiQuery/aiAssert/aiWaitFor 使用 insight 槽位；
  - 执行规划模型只写入规划槽位 `MIDSCENE_PLANNING_MODEL_*`；未配置时 Midscene 规划回退默认槽位（即视觉模型），且执行规划模型未配置时平台下发的基础四项取视觉模型；
  - 仅配置执行规划模型（无视觉模型）时，默认/规划槽位使用执行规划模型，行为与现状一致。
- `ExecuteRequest.ExecutionModel` 扩展四个可选 `vision*` 字段；`AiConfigService.toExecutionModel` 在仅配置视觉模型时将视觉模型四项同时作为基础四项下发，并附视觉四项；同时配置时基础四项取执行规划模型、视觉四项取视觉识别模型；`JobQueueService.buildEnv` 同步映射到作业容器环境变量。
- 保存校验：视觉识别模型独立保存；配置时 Base URL 与密钥必填（密钥留空沿用旧值，透传脱敏占位不覆盖）；`visionModelName`/`execModelName` 空串分别清除对应组，互不联动。两者都未配置时不向执行端下发模型（执行端沿用自身配置）。
- API Key 不再脱敏：`GET /api/platform/config` 明文返回 `apiKey`、`execApiKey`、`visionApiKey`，配置页三个 API Key 输入框改为明文回填，便于直接复制。
- AI 配置页（参数设置）视觉识别模型区块在前（"视觉识别模型（优先配置）"），执行规划模型区块在后（"执行规划模型（可选）"），各自具备 Base URL、API Key（脱敏占位）、模型名称、模型家族下拉可手填。

不在范围：按项目区分模型；模型连通性与视觉能力探测；平台自身生成模型（生成模型继续用于 YAML 生成、NLP 标准化、根因分析）。

## Capabilities

### New Capabilities

- `planning-vision-model-config`：AI 配置可分别配置视觉识别模型（优先）与执行规划模型（可选覆盖），并由平台随执行请求下发到执行端，映射为 Midscene 的默认/规划槽位与视觉识别（insight）槽位；执行规划模型未配置时使用视觉识别模型。

### Modified Capabilities

- `execution-model-config`：执行模型配置在下发、保存校验与引擎环境变量映射上扩展为执行规划模型 + 视觉识别模型两组，视觉模型优先、执行规划未配置时回退视觉模型。

## 影响

- **后端**：`AiConfig`、`ExecuteRequest.ExecutionModel`、`AiConfigService`、`AiConfigController`、`JobQueueService`、迁移 SQL。
- **执行引擎**：`models/test-case.ts`、`api/schemas.ts`、`api/openapi-schemas.ts`、`core/execution-model.ts`。
- **前端**：`views/config/index.vue`、`api/config.ts`、`stores/stats.ts`、`types/index.ts`。
- **接口**：配置读写接口新增 4 个可选字段；执行请求 `executionModel` 新增 4 个可选字段，向后兼容旧请求。
- **数据**：1 个迁移（`ai_config` 新增 4 个可空列）。
- **需要知晓**：视觉识别模型密钥会随执行请求下发给执行端（与执行规划模型密钥一致，内网可信环境已接受）；常驻 HTTP 模式引擎的模型配置在首次使用后缓存，平台修改模型配置后需重启引擎才生效（沿用既有已知限制）。
