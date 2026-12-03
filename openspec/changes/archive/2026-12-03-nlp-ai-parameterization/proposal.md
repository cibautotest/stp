# Proposal: NLP 自动参数化（AI + 环境变量）

## 背景 (Why)

用例的占位符体系（`${name}`、环境变量表、解析/渲染/缓存分片）已在 `case-parameterization-environments` 落地，但占位符**全靠用户手敲**（仅有联想补全）。用户用自然语言描述测试步骤时习惯把测试数据写死（账号、客户名、被测地址……），换环境即失效，需要手工逐个改成 `${变量名}`。本变更补上"自动把写死的数据换成占位符"这一步：以**用例业务 NLP + 所选环境的环境变量（名/值/描述）**为输入，自动给出替换候选，用户确认后写回。

## 变更内容 (What Changes)

- **两段式候选计算**（后端 `NlpParameterizationService`）：
  1. 本地精确匹配：环境变量值在 NLP 中逐字出现即为候选；保守规则——值 trim 后长度 < 3 不参与、大小写敏感、值首/尾为字母数字时前后不得紧邻字母数字（`test` 不匹配 `test111` 里的 `test`）、已有 `${}` / `$${}` token 区域内不匹配、同值多变量记为 `disambiguate`（候选列表保留）、长短值重叠取最长。
  2. AI 语义补充（`ai_config` 全局配置，同步非流式）：prompt 只带变量名 + 描述，变量值仅对"已精确出现在 NLP 中"的变量附带；AI 输出**映射清单**（`{variable, text}`）而非全文——(a) 同值多变量选谁、(b) 描述性短语 → 变量（`kind = semantic`）。后端校验：变量必须存在、`text` 必须在 NLP 中逐字存在、不得与精确匹配或已有占位符重叠；全文始终由后端拼接。AI 未配置 / 超时 / 输出不合法 → **降级**只返回精确匹配并带 `aiSkipped` 原因。
- **接口**：`POST /api/platform/parameterize/propose`（`projectId / environmentId / nlp` → 候选清单）与 `POST /api/platform/parameterize/apply`（`nlp / yamlScript? / selections[]` → 替换后的 `nlp` 与 `yaml`；纯函数，前端不重复实现替换规则）。
- **前端**：创建页与用例详情页 NLP 编辑器旁各一个「AI 参数化」按钮（未选执行环境时禁用并提示）；点击后弹出 `ParameterizeDialog` 差异确认——按变量分组、每处出现一个勾选、显示所在行原文与替换后对照；`exact` / `disambiguate` 默认勾选，`semantic` 单独分组、默认不勾选并标注"执行值将变为 xxx"；取消不写任何内容。
- **YAML 联动**：确认后把同一批勾选的映射（原文片段 → 变量）对 `yamlFlow` 做同样的字面替换，不重调 AI、不改 YAML 结构；创建页同时写回 NLP 与 YAML 编辑器，详情页写回草稿随保存一起提交。

不在范围：自动创建用例参数（对不上环境变量的数据保持原文）；「测试地址」字段参数化（NLP 内网址按普通值精确匹配，不为 `baseUrl` 开前缀口子）；登录方式字段；存量用例批量参数化；Chrome 插件端交互。

## Capabilities

### New Capabilities

- `nlp-ai-parameterization`：NLP 自动参数化的候选计算规则、AI 语义补充的输入输出契约与降级、差异确认界面、NLP 与 YAML 的同步套用。

### Modified Capabilities

无（既有占位符 / 环境能力规格不改动，本变更只消费 `environments.variables / variable_desc`）。

## 影响

- **数据库**：无迁移。
- **后端**：新增 `service/NlpParameterizationService`、`service/ParameterizationAiClient`、`controller/ParameterizationController`、`model/ParameterizeProposeRequest / ParameterizeApplyRequest` 与候选/选择对象；复用 `EnvironmentService.variablesOf`、`AiConfigService.getCurrentConfig`、`PlaceholderScanner`。
- **执行引擎**：无改动（占位符渲染、缓存分片沿用一期）。
- **前端**：新增 `api/parameterization.ts`（桶导出）、`components/common/ParameterizeDialog.vue`；改动 `views/create/index.vue`、`views/detail/index.vue`。
- **验证分工**：单测（本地匹配规则、AI 结果校验、apply 纯函数、接口薄层）、各层编译、API 实测由开发代理完成；页面端到端（真实大模型、编辑器写回）由项目负责人确认，`verification/` 提供用例清单。
