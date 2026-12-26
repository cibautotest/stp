# Design: 参数设置区分执行规划模型与视觉识别模型

## Context

- Midscene 1.12.2 的 `@midscene/shared/env` 定义三组配置：`DEFAULT_MODEL_CONFIG_KEYS`（`MIDSCENE_MODEL_*`）、`PLANNING_MODEL_CONFIG_KEYS`（`MIDSCENE_PLANNING_MODEL_*`）与 `INSIGHT_MODEL_CONFIG_KEYS`（`MIDSCENE_INSIGHT_MODEL_*`）。
- `ModelConfigManager.initialize()` 先解析默认槽位（`MIDSCENE_MODEL_NAME` 缺失时抛错），再解析 `planning` 与 `insight`；某槽位模型名为空时回退到默认槽位。任一单独槽位一旦给出模型名，必须同时有 Base URL（否则断言失败）。
- 现有平台只有 `exec_base_url / exec_api_key / exec_model_name / exec_model_family`，映射到 `MIDSCENE_MODEL_*`，覆盖全部模型调用。

## Goals / Non-Goals

**Goals:**

- 视觉识别模型作为优先/基础配置项，可单独配置并独立生效；执行规划模型作为可选覆盖，配置后仅覆盖执行规划槽位。
- 执行规划模型未配置时，执行规划与默认槽位使用视觉识别模型。
- 只配置执行规划模型时行为与现状一致；同时配置时视觉识别使用视觉模型、执行规划使用规划模型。
- 旧引擎忽略 `executionModel` 中新增的可选字段，兼容。

**Non-Goals:**

- 区分平台自身生成模型与执行模型（已有 `base_url/api_key/model_name/model_family` 负责生成模型）。
- 不探测模型能力；不改变 Midscene 进程内首次配置缓存行为。

## Decisions

### D1 视觉识别模型为优先配置，既有 `exec_*` 为可选执行规划模型

`ai_config` 新增 `vision_base_url`、`vision_api_key`、`vision_model_name`、`vision_model_family` 四个可空列，与 `exec_*` 同一行。两组互相独立：视觉模型可单独配置；执行规划模型可单独配置或覆盖视觉模型。历史数据无需迁移（原 `exec_*` 继续生效，视觉组为 NULL）。

组合语义：

| 配置情况 | 执行规划 / 默认槽位 | 视觉识别槽位 |
|---|---|---|
| 仅视觉识别模型 | 视觉识别模型 | 视觉识别模型 |
| 仅执行规划模型 | 执行规划模型 | 回退默认（执行规划模型） |
| 两者都配置 | 执行规划模型 | 视觉识别模型 |
| 两者都未配置 | 不下发，执行端沿用自身环境变量 | 同左 |

### D2 Midscene 环境变量映射（Locate 走默认槽位）

Midscene 1.12.2 的实际调用位置：`TaskBuilder.createLocateTask` 的 `service.locate(...)` 使用**默认模型槽位**（`defaultModel`）；`aiQuery/aiAssert/aiWaitFor` 使用 `insight` 槽位；`aiAct/aiTap/aiLocate` 的任务规划使用 `planning` 槽位。因此：

- 视觉识别模型四项（`vision*`）→ 默认槽位 `MIDSCENE_MODEL_*`（视觉定位 Locate 与默认兜底）＋ `MIDSCENE_INSIGHT_MODEL_*`（aiQuery/aiAssert/aiWaitFor）；视觉模型未配置时默认槽位使用基础四项、insight 恢复执行端自身配置。
- 执行规划模型（基础四项）→ 仅规划槽位 `MIDSCENE_PLANNING_MODEL_*`；未配置/缺 Base URL 或模型名时恢复执行端自身配置，Midscene 规划回退默认槽位（视觉模型或基础模型）。
- 平台节点容器的 `JobQueueService.buildEnv` 与引擎 `applyExecutionModel` 使用同一映射规则。

为避免"单个槽位有模型名但缺 Base URL 导致 Midscene 断言失败"：
- 仅当基础模型 `baseUrl` 与 `modelName` 均非空时才写入 `MIDSCENE_PLANNING_MODEL_*`，否则恢复执行端自身该组环境变量（规划调用回退默认槽位）；
- 仅当视觉模型 `visionBaseUrl` 与 `visionModelName` 均非空时才写入 `MIDSCENE_INSIGHT_MODEL_*`，否则恢复执行端自身该组环境变量（通常不存在，Midscene 回退默认槽位）；
- 逐字段非空才写入，缺失项恢复执行端自身配置，与既有 `applyExecutionModel` 规则一致。

### D3 保存校验（`AiConfigController`）

沿用 `execModelName == null` 不修改 / `""` 清除 / 非空更新的约定。视觉识别模型：
- `visionModelName == null` → 不修改视觉组；
- `visionModelName == ""` → 清除视觉组四个字段；
- `visionModelName` 非空 → 独立保存（不要求先配置执行规划模型）；`visionBaseUrl` 必填（400 `缺少视觉识别模型 Base URL`）；`visionApiKey` 为空时沿用库中旧值，新旧都没有返回 400 `缺少视觉识别模型密钥`。
- 清空执行规划模型与视觉识别模型互不联动；清空执行规划后执行自动使用视觉模型。
- API Key 不再脱敏：GET 明文返回 `apiKey / execApiKey / visionApiKey`；保存时仍由 `resolveApiKey` 处理空白值（保留原 key）并兼容旧版前端回传的脱敏占位。

### D4 下发载荷与链路

扩展既有 `ExecuteRequest.ExecutionModel`（而非新增顶层字段），新增可选 `visionBaseUrl / visionApiKey / visionModelName / visionModelFamily`。`AiConfigService.toExecutionModel`：
- 执行规划模型与视觉识别模型都未配置 → 返回 null（不下发）；
- 仅执行规划模型 → 基础四项取 `exec*`，不带视觉字段；
- 仅视觉识别模型 → 基础四项与视觉四项都取 `vision*`（执行规划未配置时使用视觉模型）；
- 两者都配置 → 基础四项取 `exec*`（执行端写入 planning 槽位），视觉四项取 `vision*`（执行端写入默认与 insight 槽位）。

链路复用既有四层同步：`ExecuteRequest` → `JobQueueService.appendItem` 持久化完整 JSON → `buildPayload` 读取首条用例 `executionModel` → `buildEnv` 写入容器环境变量；本地执行机路径 `CaseExecutionService` / `CreateAndExecuteService` / `ExecutionService` 仍调用 `resolveExecutionModel()` 随请求下发。引擎侧 `api/schemas.ts`、`api/openapi-schemas.ts`、`models/test-case.ts`、`core/worker.ts` 透传至 `applyExecutionModel`。

### D5 平台节点回退

节点链路 `resolveExecutionModelOrFallback()` 优先使用 `toExecutionModel` 结果（视觉模型单独配置时也生效），两者都未配置才回退生成模型配置；生成模型也没有时返回 null（提交时报错）。

### D6 前端参数设置

`views/config/index.vue` 将"视觉识别模型（优先配置）"区块放在前，"执行规划模型（可选）"区块在后；两个区块使用相同四个字段与可手填模型家族下拉。视觉模型提示可单独配置、执行规划模型留空则沿用视觉识别模型。`apiKey / execApiKey / visionApiKey` 从 GET 明文回填到普通文本输入框，便于直接复制；清空后保存时后端保留原 key；保存前校验视觉模型 Base URL，缺密钥由后端返回 400。

## Risks / Trade-offs

- 常驻 HTTP 模式引擎在进程内首次使用模型后缓存 Midscene 模型配置，平台修改/清除规划或视觉模型后需重启引擎才生效（既有 `execution-model-config` 已知限制）；纳管节点每次执行新容器不受影响。
- Midscene 默认槽位仍是必需配置且承载 Locate 视觉定位：视觉模型优先写入默认与 insight 槽位，执行规划模型只写 planning 槽位；两者都未配置或视觉模型缺 Base URL 时由基础四项兜底。
- 视觉识别模型密钥随请求下发与作业 JSON 持久化，安全边界与既有执行模型一致。

## Migration Plan

1. Flyway 自动执行 `V20261223.2__add_ai_vision_model_config.sql`（新增 4 个可空列，`ai_config` 现有记录视觉组为 NULL）。
2. 旧数据仅 `exec_*` 时行为保持不变（默认/规划槽位使用执行规划模型，未下发 insight 变量，Midscene 回退默认）。
3. 管理员在参数设置页可只填写视觉识别模型即可生效；需要不同规划模型时再填写执行规划模型覆盖。
4. 回滚：清空对应模型名称即可恢复；平台回滚后旧代码不读取 `vision_*`，引擎没有 insight 下发会回退默认/本地配置。

## 单测落点

- 后端 JUnit + Mockito：`AiConfigServiceTest`（仅规划 / 仅视觉回退规划 / 两者分别解析 / 都未配置）、`AiConfigControllerTest`（脱敏、沿用密钥、清空、视觉独立配置与缺 Base URL/密钥、清空规划不联动视觉、清空规划同时更新视觉）、`JobQueueServiceTest`（容器环境变量默认+planning+insight 映射、仅视觉模型满载槽位、未配置视觉时不写 insight）。
- 引擎 Vitest：`test/execution-model.test.ts`（基础模型写默认+planning、视觉模型写 insight、缺字段恢复自身配置、未下发恢复、队列透传）。
