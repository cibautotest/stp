# 设计：NLP 自动参数化（AI + 环境变量）

## Context

> 以下决策来自 2026-12-01 与用户逐项确认的 grill 会话（A/B/C/E 分支），F 分支按项目既有约定由开发代理确定。

- 一期占位符体系已就绪：`${name}` 语法与扫描器 `PlaceholderScanner`、环境变量表 `environments.variables`（name → value）与 `variable_desc`（name → 描述）、`YAML_SYSTEM_PROMPT` 已要求 AI 原样保留 `${}`，`NlpStandardizationService` 不拆分占位符。本变更只需产出"写死值 → `${name}`"的文本改写。
- 创建页：业务 NLP 在 `nlpInstruction`（`PlaceholderEditor`），YAML 在 `YamlEditor`（`v-model:yaml-value` + `loadFromYaml()`），生成脚本后 `confirmGeneratedScript` 同时回写两者。详情页：NLP `nlpText`、YAML `yamlContent`（只读展示，随 `handleSave` 提交 `yamlFlow`）。两页都有用例级「执行环境」下拉（草稿值 `caseEnvId`）。
- 平台 AI 调用模式：`YamlGeneratorService` 用 `ai_config` 全局配置 + Hutool `HttpRequest` 调 `/chat/completions`，非流式 `timeout(60000)`。本变更沿用同一配置源与调用方式。

## Goals / Non-Goals

**Goals**

- 用户写死的、能对上所选环境变量的数据，一键变成 `${变量名}`，NLP 与已生成 YAML 同步。
- 替换可审、可逆：每处出现可单独勾选；取消不写任何内容；会改变执行数据的语义替换默认不勾选。
- AI 不可用时功能仍可用（退化为纯精确匹配）。

**Non-Goals**

- 自动创建用例参数；测试地址字段；登录方式字段；存量批量；插件端；YAML 重新生成。

## Decisions

### D1. 只替换能对上环境变量的数据

输入 = 业务 NLP + 所选环境的变量。对不上任何变量的数据保持原文，不自动新建用例参数（`test_cases.params`），用户可手动声明或补环境变量。用户确认（A-1）。

### D2. 只改 NLP 描述；测试地址不动

参数化对象只有业务 NLP（不含登录拼接、不含免登录网址前缀）。NLP 内出现的网址按普通值走精确匹配，**不**为 `baseUrl` 开前缀匹配口子；「测试地址」字段由用户自行填写 `${baseUrl}`（已有联想补全）。用户确认（A-2）。

### D3. 两段式：本地精确匹配 + AI 语义补充

用户确认（B-1）。AI 的职责被精确匹配挤压后只剩两类（B-4）：

| kind | 含义 | 默认勾选 |
|---|---|---|
| `exact` | 环境变量值逐字出现在 NLP 中，唯一变量 | 是 |
| `disambiguate` | 同一段文字等于多个变量的值，AI（或确定性兜底）选出其中一个；`candidates` 保留全部候选 | 是 |
| `semantic` | NLP 中没有出现任何变量值，AI 根据变量名/描述把一段描述性短语映射到变量（如"测试环境地址" → `baseUrl`）；**执行值会变为该变量的值** | 否 |

**本地精确匹配规则**（B-2，保守规则）：

1. 候选值 = `EnvironmentService.variablesOf(env)`（含 `baseUrl` 合并），以 trim 后的值匹配；**长度阈值按字符类型区分**（实施时的解释性决定）：ASCII 值 trim 后长度 < 3 不参与（短英文 / 数字误伤高发）；含汉字的值 ≥ 2 即参与（2 字姓名是最典型的中文值，grill 确认文本中"中文值照常整串匹配"以此为准）。
2. 大小写敏感；`indexOf` 逐个找非重叠出现。
3. 边界：值首字符为 `[A-Za-z0-9_]` 时，出现处前一字符不得为 `[A-Za-z0-9_]`；值尾字符为 `[A-Za-z0-9_]` 时，后一字符不得为 `[A-Za-z0-9_]`。中文值无边界约束。
4. 受保护区域：`PlaceholderScanner.tokenize` 产出的 `PLACEHOLDER` / `ESCAPE` token 区间内不匹配（已有 `${custName}`、`$${x}` 不会被二次改写）。
5. 同一区间被多个变量命中 → `disambiguate`；不同区间重叠 → 取起点最靠前、最长者（左最长），被覆盖者丢弃。
6. 精确匹配阶段的结果**不依赖 AI**。

**AI 调用契约**：

- 配置：`ai_config`（`AiConfigService.getCurrentConfig`）；未配置 → `aiSkipped = "AI 未配置"`。
- 调用：`POST {baseUrl}/chat/completions`，`temperature = 0`，`timeout 30s`，非流式；独立 Bean `ParameterizationAiClient.complete(system, user)` 便于单测 Mock。非 2xx 时记录上游响应体（与 `NlpStandardizationService` 一致），便于定位模型名 / 配置问题。
- Prompt（system）：说明任务为"把测试步骤文本中的写死数据对应到环境变量"，要求**只输出 JSON** `{"mappings":[{"variable":"...","text":"..."}],"disambiguate":[{"text":"...","variable":"..."}]}`，`text` 必须是原文中逐字存在的片段，禁止改写其它文字。
- Prompt（user）：`{"variables":[{"name","description","value"?}],"ambiguous":[{"text","candidates":[...]}],"text":NLP}`。**`value` 只对"已精确出现在 NLP 中"的变量附带**，其余变量只给 `name / description`，避免密码类值平白进入 prompt。
- 输出解析：去掉 ```` ``` ```` 围栏、取首个 `{` 到最后一个 `}`，`JSONUtil.parseObj`；任何异常 → `aiSkipped`。

**AI 结果校验**（后端，逐条）：

- `mappings[]`：`variable` 必须是环境变量；`text` 非空白、长度 ≤ 50、在 NLP 中逐字出现（非重叠出现，排除受保护区域）；与精确匹配区间重叠、或与其它已接受 mapping 重叠 → 丢弃；`text` 恰好等于某变量值 → 丢弃（已由精确匹配覆盖）。通过的记为 `semantic`。
- `disambiguate[]`：`text` 必须对应一个 `disambiguate` 区间，`variable` 必须在其 `candidates` 内，否则忽略；命中的区间改为该变量（kind 仍为 `disambiguate`，`candidates` 保留）。
- AI 未对某 `disambiguate` 区间给出选择 → 确定性兜底：有描述的变量优先，其次按名称字母序。

### D4. AI 输出片段映射清单，不输出全文（B-3）

全文由后端 `apply` 拼接。AI 永远无法改写 NLP 中"未被映射"的文字；映射本身还要过 D3 的校验。

### D5. 触发：手动按钮 + 差异确认（C-1）

- 创建页「执行方式」按钮组、详情页描述区底部（"根据描述重新生成脚本"旁）各加「AI 参数化」按钮；`caseEnvId` 为空时禁用，tooltip "请先选择执行环境"。
- 点击 → 调 `propose` → 弹 `ParameterizeDialog`。弹窗内容：
  - 顶部：环境名、候选数；`aiSkipped` 非空时黄条提示（"AI 语义补充不可用：{原因}，仅展示精确匹配结果"）；没有任何候选 → 空状态"未发现可参数化的内容"。
  - 按变量分组：组头 `${var}` ← 当前值 `xxx`（描述）；`disambiguate` 显示候选列表；`semantic` 组排在最后、带 warning 标签"执行值将变为 xxx"。
  - 每处出现一行：勾选框 + 行号 + 对照（原文中该片段 `<mark>` → `${var}`）。
  - 底部：取消 / 应用到 NLP 与 YAML（已勾选 0 处时禁用）。
- 应用：前端把勾选的 `{variable, text, kind}` 发给 `apply`，用返回的 `nlp / yaml` 写回编辑器；取消不写任何内容。应用后编辑器自身的撤销栈可回退。

### D6. 同一批映射同步套用到 YAML（C-2）

`apply` 对 `yamlScript` 用同一组 `(text → variable)` 做字面替换：`exact / disambiguate` 走与 NLP 相同的边界与受保护区域规则，`semantic` 为逐字出现即替换（排除受保护区域）。不重调 AI、不改 YAML 结构；YAML 中找不到对应片段的，`yamlReplaced` 计数为 0，前端提示"YAML 中未找到对应片段，如需同步请重新生成脚本"。创建页同时 `nlpInstruction` 与 `yamlContent` + `loadFromYaml`；详情页写 `nlpText / yamlContent` 草稿，随保存提交。

### D7. 存量批量不纳入（E-1）

只做创建页 + 详情页的单用例参数化；"标准化存量用例"式的批量参数化留二期。

### D8. 接口形态

- `POST /api/platform/parameterize/propose`，请求 `ParameterizeProposeRequest{projectId(@NotBlank), environmentId(@NotBlank), nlp(@NotBlank, ≤20000)}`；`projectId` 不存在 404，`environmentId` 不属于该项目 400（`EnvironmentService.resolveEffective`）。响应：
  ```
  { environmentId, environmentName, aiSkipped?: string,
    items: [{ id, variable, kind: exact|disambiguate|semantic, text, value, description,
              candidates?: [name...], occurrences: [{ index, line, before, after }] }] }
  ```
  `occurrences[].index` 是该 `text` 在 NLP 中的第几次出现（0 起，按 D3/D6 同一套查找规则，`apply` 用同一函数定位，保证序号对齐）；`before / after` 为所在行原文与替换后对照。
- `POST /api/platform/parameterize/apply`，请求 `ParameterizeApplyRequest{nlp(@NotBlank), yamlScript?(≤200000), selections: [{variable, text, kind}] (≤200)}`；响应 `{ nlp, yaml, nlpReplaced, yamlReplaced }`。不查库、不调 AI。
- 候选上限：`items` 最多 200；`exact` 出现次数不限（受 NLP 长度约束）。

### D9. 单测边界（red-green）

- `NlpParameterizationServiceTest`：精确匹配六条规则逐条、AI 结果校验（未知变量 / 不在原文 / 与精确重叠 / 等于变量值 均丢弃；合法 semantic 保留；disambiguate 选候选 / 非法候选忽略 / 未给出兜底）、AI 异常降级、`apply`（仅勾选处替换、多处、YAML 同步、无勾选逐字节一致、序号与 propose 对齐）。
- `ParameterizationControllerTest`：404 / 400 / 200 透传；apply 的校验注解。
- 前端：`ParameterizeDialog` 的分组与默认勾选逻辑抽成纯函数 `utils/parameterize.ts#groupProposals`，Vitest 覆盖。

### D10. 过程流式可见（2026-12-01 第二次 grill 会话确认）

> 用户反馈：AI 参数化等待久、页面一直转圈，无法感知后台执行到哪；希望看到精确匹配了哪些变量、AI 思考过程、AI 替换结果。

- **传输（A）**：新增 `POST /api/platform/parameterize/stream`（SSE），与 `nlp-to-yaml/stream` 同一套 `SseEmitter` + 10s 心跳模式；同步接口 `propose` 保留给 API 调用方。事件序列：`started → exact → variables → reasoning* → ai → complete | error`。
- **阶段（B）**：`exact`（精确匹配候选 + 耗时，毫秒级到达）→ 页面**立即渲染可勾选**，不再整体转圈；`variables`（发给 AI 的变量清单：名、描述、是否附带值）；`reasoning`（`reasoning_content` 增量，JSON `{delta}` 以避免 SSE 多行问题）；`ai`（每条映射的 **verdict**：采纳/丢弃 + 原因，AI 原始输出，耗时，`error`）；`complete`（最终提案，与同步结果一致）。
- **透明度（C）**：弹窗"执行过程"面板展示四段时间线（本地精确匹配 → 发送环境变量给 AI → AI 思考中 → 校验 AI 结果，含计数/已等待秒数/采纳丢弃数）、变量标签（含值/不含值）、AI 思考原文（可滚动、自动到底）、AI 映射与校验结论表（丢弃原因：变量不存在 / 片段不在原文中 / 片段等于变量值 / 与精确匹配重叠 / 片段长度不合法 / 重复条目 / 候选变量不合法）。面板可折叠，默认展开。
- **等待期间交互（D）**：精确匹配到达即可"应用"（AI 仍在思考时应用会先中断流）；底部"停止 AI，仅用精确匹配"按钮中断 SSE 并保留精确匹配结果；关闭弹窗自动中断；AI 阶段 `readTimeout` 30s → **120s**（与 YAML 生成一致），面板显示"AI 已等待 N 秒"。
- **服务端重构**：`applyAi` 改为返回 `List<Verdict>`（同步与流式共用，不再静默丢弃）；`buildPrompt` 同时返回"发给 AI 的变量清单"；`ParameterizationAiClient.stream` 新增；`proposeStreaming(nlp, env, Sink)` 用 `Sink` 接口推事件，单测用列表捕获。
- **prompt 收紧**（实测发现）：AI 曾把"账号""客户姓名"等字段标签当作语义映射；system prompt 追加"输入框/控件名称与字段标签不是数据，禁止映射"。

## Risks / Trade-offs

- [AI 把具体数据误判为"描述性短语"] → `semantic` 默认不勾选 + 显式标注执行值；用户不勾即不改。
- [AI 输出不合法] → 解析失败整体降级为精确匹配，不阻断；单条不合法只丢该条。
- [变量值含密码类进入 prompt] → 只对"已出现在用户 NLP 中"的变量附带值，这些值本来就在用户文本里。
- [短值（3 位）误伤] → 边界规则 + 每处可取消；长度 < 3 不参与。
- [YAML 中文本与 NLP 不一致（AI 生成时改写）] → `yamlReplaced = 0` 时提示重新生成；不做 YAML 结构级匹配。
- [思考型模型语义补充耗时 60–90 秒] → 精确匹配毫秒级先到可操作；思考过程实时可见 + 已等待秒数；可随时"停止 AI"；服务端 120s 超时。
- [AI 把字段标签当语义映射] → `semantic` 默认不勾选 + prompt 明确禁止 + verdict 表可见；用户不勾即不改。
- [apply 按出现序号定位，前端传回的 text 与后端查找规则不一致] → propose 与 apply 共用同一查找函数与 `kind` 参数；单测覆盖对齐。

## Migration Plan

1. 无 SQL；部署 platform-service jar + 前端 dist；执行引擎无改动。
2. 回滚：前端回退即无入口；后端两个新接口闲置。
