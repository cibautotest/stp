# Design: AI 配置拆分生成模型与执行模型并由平台下发

## Context

动机见 `proposal.md`。与设计相关的现状：

- `ai_config` 是全局单行表（`AiConfigService.getCurrentConfig()` 为 `LIMIT 1`），Controller 直接用实体 `AiConfig` 作出入参 DTO；`apiKey` 只在 GET 出参时脱敏，保存时为 null 则沿用旧值。
- 平台自调大模型的三处（`YamlGeneratorService`、`NlpStandardizationService`、`RootCauseAnalysisService`）都经 `getCurrentConfig()`，只用 `baseUrl + apiKey + modelName`。
- 下发执行端的请求 `ExecuteRequest` 里与 AI 配置有关的只有 `headless` 与 `screenshotMode`。
- 引擎侧：`config.ts` 的 zod schema 不含任何 `MIDSCENE_MODEL_*`；`src/` 内没有任何地方读取或设置它们；4 处 `new PlaywrightAgent(page, {...})` 都不传模型配置。模型完全由 `@midscene/web/playwright` 读进程环境变量。
- 组装 `ExecuteRequest` 的路径有三条：`CaseExecutionService.buildExecuteRequest`、`CreateAndExecuteService`、`ExecutionService`（旧入口）。
- 前端配置页的模型家族下拉是 `gpt / claude / gemini / other` 四个展示分类。

## Goals / Non-Goals

**Goals:**

- 未配置执行模型时，所有链路行为与现状逐字节一致。
- 配置后，换执行模型只改平台一处。

**Non-Goals:**

- 按项目或按用户区分模型；模型可用性探测；平台节点上的默认回退（在 `managed-node-scheduling` 的派发服务里做）。

## Decisions

### D1 执行模型字段加在 `ai_config` 同一行

新增 `exec_base_url`、`exec_api_key`、`exec_model_name`、`exec_model_family` 四个可空列。表本身就是全局单行，拆表的收益为零。

### D2 "未配置 / 修改 / 清除"用字段是否为 null 区分

```
execModelName == null            → 本次不改执行模型
execModelName == ""              → 清除整组四个字段
execModelName 非空               → 更新；execApiKey 为 null 时沿用旧值
                                   此时若旧值也为空 → 400 "缺少执行模型密钥"
```

与现有 `apiKey == null 沿用旧值` 的约定一致，前端清空输入框时传空串即可触发清除。

### D3 执行模型家族用 Midscene 家族标识，不复用生成模型的分类

生成模型的 `gpt/claude/gemini/other` 是展示分类，而 Midscene 的 `MIDSCENE_MODEL_FAMILY` 需要具体标识（如 `qwen3-vl`、`ui-tars`）。执行模型家族做"下拉常用值 + 可手填"，后端只校验长度（≤50）。

### D4 引擎通过进程环境变量应用模型配置

`PlaywrightAgent` 的构造选项里没有模型配置入口，Midscene 读的是环境变量。因此在 `Worker.execute` 开头调用 `applyExecutionModel(task.executionModel)`：有值则写入四个 `MIDSCENE_MODEL_*`，无值则不碰。执行入口集中在一处，4 个 Agent 创建点都晚于它。

约束：进程内并发执行共享同一份环境变量。当前 AI 配置是全局单份，所有执行的下发内容相同，不构成问题；将来若按项目区分模型，需要改为每次执行前设置并在执行期间互斥，届时另议。

实施时发现的补充约束：Midscene 在进程内第一次使用模型时读取环境变量并缓存模型配置，之后不再重新读取。因此这种方式只在"每次执行一个新进程"时完全可靠（纳管节点上的作业容器）。常驻的 HTTP 模式引擎在第一次使用模型后固定使用当时的配置，平台之后修改或清除执行模型，需要重启引擎才生效。引擎在未收到执行模型时会把环境变量恢复为启动时的自身配置，但这不能让 Midscene 重新读取缓存。详见 `verification/evidence.md` 第 4 节。

备选：给 `PlaywrightAgent` 传 `modelConfig` —— 该选项在当前 Midscene 版本（1.12.2）的封装里未暴露，且会偏离官方约定。

### D5 未配置时不下发，而不是下发生成模型

若"未配置就下发生成模型"，自建执行机会从自己的 `.env` 模型被切换成平台的生成模型，属于未告知的行为变化。因此本变更严格"配置了才下发"。平台节点上容器没有 `.env`，必须有模型，这个回退由 `managed-node-scheduling` 的派发服务在平台节点链路上完成。

### D6 三条组装路径共用一个解析方法

新增 `AiConfigService.resolveExecutionModel()`：已配置返回 `ExecutionModel` 负载，否则返回 null。三处组装 `ExecuteRequest` 的代码各加一行调用，避免三处各写一遍判断。

### D7 请求字段走引擎既有的四层同步

`models/test-case.ts`（`TestCaseInput.executionModel`）→ `queue/interface.ts`（`QueueTask`）→ `core/orchestrator.ts`（两处 enqueue）→ `core/worker.ts`；`api/schemas.ts` 的 zod schema 与 `api/openapi-schemas.ts` 同步。漏任何一层都会静默丢失。

## Risks / Trade-offs

- [自建执行机在请求体里收到平台模型密钥] → 内网可信用户，已确认接受；记入 proposal。
- [`ExecutionService` 把整份 `AiConfig` 序列化进 `test_cases.ai_config_snapshot`] → 升级后快照会多带执行模型密钥。属历史问题，本次不动，已在 proposal 标注。
- [GET 的脱敏对长度 ≤4 的密钥原样返回（现有逻辑）] → 新字段复用同一方法，行为一致；不在本次修复。
- [误把纯文本模型配成执行模型导致执行失败] → 页面明示"需支持视觉理解"；不做探测。
- [`execute-service/.env` 已被 git 跟踪且含真实密钥] → 属仓库管理问题，应移出跟踪并轮换密钥；不在本变更的代码范围内，但需在交付时提醒。

## Migration Plan

1. 执行迁移 `V20261214.3__split_ai_execution_model.sql`（新增 4 个可空列，平台启动时由 Flyway 自动执行）。
2. 部署平台：四个字段为空，行为不变。
3. 升级引擎（自建执行机需自行更新）。
4. 管理员在 AI 配置页填写执行模型并保存，此后所有执行使用下发的模型。
5. 回滚：清空执行模型即恢复"未下发"；平台回滚后引擎收不到该字段，沿用环境变量。

## 单测落点

- 后端 JUnit + Mockito：`resolveExecutionModel`（未配置返回 null、已配置四字段齐全）；保存逻辑的"null 不改 / 空串清除 / 缺密钥 400"。
- 引擎 Vitest：`applyExecutionModel` 的映射（四字段写入、缺字段不写入、无值不改动环境变量）。
