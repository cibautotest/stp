# Proposal: AI 配置拆分生成模型与执行模型并由平台下发

## 背景 (Why)

平台的 AI 配置（`ai_config` 表、AI 配置页）目前只影响脚本生成，不影响执行：`ExecuteRequest` 没有任何模型字段，执行时 Midscene 用的模型完全来自执行机本地的 `.env`（`MIDSCENE_MODEL_*`）。这是两套互不相干的配置：

- 在 AI 配置页换模型对执行不生效，容易踩坑；
- 模型密钥散落在每台执行机的 `.env` 里，平台纳管的临时容器没有 `.env`，无从获得模型配置。

生成需要的是文本模型，执行需要的是视觉模型，两者本就可能不同，所以拆成两个独立配置项，并由平台统一下发。

## 变更内容 (What Changes)

- `ai_config` 新增一组可空的"执行模型"字段：`exec_base_url`、`exec_api_key`、`exec_model_name`、`exec_model_family`。
- `AiConfig` 实体、`GET/POST/PUT /api/platform/config` 同步扩展；执行模型密钥的脱敏规则与现有 `apiKey` 一致。
- `ExecuteRequest` 新增嵌套字段 `executionModel {baseUrl, apiKey, modelName, modelFamily}`；平台在配置了执行模型时随执行请求下发，未配置时不带该字段。
- 执行引擎把 `executionModel` 接入请求字段四层同步，并在每次执行开始前写入进程环境变量 `MIDSCENE_MODEL_*`，对本次执行生效；未下发时沿用执行机自身 `.env`，行为不变。
- AI 配置页新增"执行模型（可选）"区块，留空表示不下发。
- 执行模型的模型家族改为"常用值下拉 + 允许手填"，以 Midscene 的家族标识为准（如 `qwen3-vl`），不再沿用生成模型的 GPT/Claude/Gemini/其他四个展示分类。

不在范围：按项目区分模型；模型连通性与视觉能力探测；`test_cases.ai_config_snapshot` 快照内容的调整（现状会把整份配置序列化进快照，属历史问题，另行处理）。

## Capabilities

### New Capabilities

- `execution-model-config`：AI 配置包含可选的执行模型；配置后由平台随执行请求下发，执行端以此覆盖自身模型环境变量。

### Modified Capabilities

无（`openspec/specs/` 当前为空）。

## 影响

- **后端**：`AiConfig`、`AiConfigService`、`AiConfigController`、`ExecuteRequest`、`CaseExecutionService`、`CreateAndExecuteService`、迁移 SQL。
- **执行引擎**：`models/test-case.ts`、`queue/interface.ts`、`api/schemas.ts`、`api/openapi-schemas.ts`、`core/orchestrator.ts`（两处 enqueue）、`core/worker.ts`，新增模型配置应用函数。
- **前端**：`views/config/index.vue`、`api/config.ts`、`stores/stats.ts`（`useConfigStore`）、`types/index.ts`。
- **接口**：配置读写接口新增 4 个可选字段；执行请求体新增可选嵌套字段，均向后兼容。
- **数据**：1 个迁移（新增 4 个可空列）。
- **需要知晓**：配置执行模型后，自建执行机会在执行请求体里收到平台的模型密钥（内网可信用户，已确认接受）。
