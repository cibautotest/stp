# Design: 用例步骤级补充上下文（step-context-config）

## D1 数据载体与绑定方式

- 采用**方案 A：独立结构化字段**，不把上下文写进 `nlp` 文本。
- `test_cases.step_contexts` 存 JSON 稀疏对象：`{"<nlp 非空行 0-based 序号>": "<context>"}`；无上下文的步骤不出现键。
- 长度限制：单步上下文 ≤ 2000 字符；整体规范序列化 JSON ≤ 20000 字符；服务端保存时 trim、丢弃空值；键必须是非负整数且小于 `nlp` 非空行数，非法返回 400。
- API 字段为 JSON 字符串，与 `caseVariables` 风格一致；实体基础 `@Size(max = 200000)`，语义长度由 `StepContexts` 校验。
- `PUT /cases/{id}`：`stepContexts == null` 表示不修改；显式传值（含 `{}`）校验后整体替换；只改 `nlp` 未传 `stepContexts` 时按行匹配迁移旧上下文；上下文变更不把录制脚本置 STALE。

## D2 行匹配迁移（`StepContexts.migrate` / 前端 `reconcileContextsByLines`）

- 对旧/新 `nlp` 非空行做 LCS 文本匹配作为锚点；
- 锚点之间行数相等的区间按位置沿用原行上下文（支持等长替换）；
- 行数不等的区间（插入/删除/拆分）丢弃该区间上下文，不猜测归属；
- 前后端算法保持一致，纯函数单测覆盖。

## D3 各链路保真

- **气泡编辑**：`BubbleStep.context` 随步骤对象移动，改指令文本保留同一步上下文；
- **AI 标准化（创建自动 / 批量）**：`NlpStandardizationService.standardizeWithContexts` 把带 context 的行按原样保护（与 `批量填写：` 行同思路），其余连续块照常标准化，输出后按块行数重算被保护行索引；
- **NLP 优化工作台**：`NlpOptimizeWorkbench` 接收页面当前 `stepContexts`；应用结果时按后端 `NlpOptimizeStep.sourceIndex`（原非空行 1-based）回挂：1:1 或一行拆多条时每条继承同一 context；无 sourceIndex 兜底按行匹配；工作台内只读展示上下文，不编辑；
- **参数化工作台**：只做行内值替换、不改行结构，按行号保序保留；工作台右栏只读展示已有上下文清单；
- **旧入口兜底**：服务端写入时对只传 `nlp` 的请求按行匹配迁移，无法对齐丢弃并记录日志。

## D4 执行端三模式

- **NLP 模式**：平台 `ExecuteRequest` 新增 `Map<String,String> stepContexts`（仅 NLP 模式下发，按最终 nlp 迁移）；引擎四层同步 `TestCaseInput.stepContexts` → `QueueTask.stepContexts` → `toQueueTask`（HTTP/作业共用）→ `worker`；`renderTaskInput` 对 context 值逐个渲染占位符；`runNlp` 按非空行序号取 context，`agent.aiAct(line, buildAiActOptions(dynamic, context))`；自定义上传/下载步骤的 `aiAct` 同样携带 context；
- **YAML 模式**：不读 `stepContexts`，运行时以 `yamlFlow` flow item 的 `context` 为真源（Midscene SDK 原生透传）；YAML 生成时 `YamlGeneratorService` 在用户消息末尾追加 `【步骤上下文补充】`（按非空行 1-based 编号）并在系统提示词追加 context 规则，要求写入对应动作的 `context` 字段且不混入 `prompt`；修改 YAML 内 context 随现有 `yamlFlow` 变更自动置录制脚本 STALE；
- **CODE 模式**：本期不做，`stp.ai` 等签名不变；
- **变量/参数**：`refreshVariableRefs` 扫描 `step_contexts` 值；`CaseExecutionService.hasPlaceholder/parameterTexts`、`DebugExecutionService` 占位符解析包含上下文值。

## D5 缓存与录制语义

- Midscene plan cache key 已包含单步 context（`cachePrompt = buildPromptWithContext(prompt, context)`），新增/修改某步 context 自然 miss 一次并写回新缓存，无需清空整份 `cache_content`；
- `step_contexts` 变更不触发 `script_status = STALE`，`CaseContentDigest` 保持只算 `nlp + yamlFlow`。

## D6 前端交互

- `StepBubbles.vue` 每步新增「添加上下文 / 上下文」按钮与只读摘要；编辑框为多行，复用 `PlaceholderEditor`（支持 `${` 联想），显示字数 `n/2000`；空步骤被忽略（与 `stepsToNlp` 一致）；
- 创建页新增「步骤气泡 / 上下文」展开按钮，不依赖 AI 优化；文本编辑时步骤同步保真；
- 详情页默认气泡展示；`initSteps` 从 `detail.stepContexts` 回填；保存时 `nlp` 与 `stepContexts` 成对提交；
- 保存前校验单步 2000 / 整体 20000；生成 YAML 时将当前步骤上下文传给流式接口。

## 风险与取舍

- 带 context 的行在自动标准化时不送 AI，因此不会被拆句或自动补 `【动态】` 标记；用户在配置上下文时可自行写 `[动态]`。
- YAML 模式下 `step_contexts` 与 `yamlFlow` 不同步生成：修改步骤上下文后需重新生成 YAML 才对 YAML 模式生效（与现有「NLP 变更需重新生成 YAML」提示一致）。
- 参数化 / 标准化等行数变化的极端场景不猜测 context 归属，按丢弃处理。
