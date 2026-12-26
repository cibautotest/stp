# Proposal: 用例步骤级补充上下文（step context）

## 背景 (Why)

测试人员在描述业务步骤时，某些步骤需要额外的执行提示（例如「这是一个很长的下拉选项框，看不到目标选项时先向下滚动再匹配」）。
这类说明属于 AI 执行上下文，不应混入业务步骤描述，否则会让 NLP 描述膨胀、影响阅读与后续生成/优化。

Midscene 原生支持 `agent.aiAct(prompt, { context })` 与 YAML flow item 的 `context` 字段，但平台此前没有把步骤级上下文配置起来：
NLP 模式逐行 `aiAct` 不传 context，YAML 仅有全局 `agent.aiActContext`，前端也无法按步骤编辑上下文。

## 目标 (What)

为每个步骤提供独立的「补充上下文」配置：

- 落库到 `test_cases.step_contexts`（JSON 稀疏对象，键为 nlp 非空行 0-based 序号），`nlp` 业务描述保持纯净；
- 前端在步骤气泡上配置每步上下文：创建页（不依赖 AI 优化）、详情页均可编辑；NLP 优化 / 参数化工作台只读展示；插件本期不加编辑 UI；
- 上下文支持 `${变量/参数}` 占位符，纳入 variable_refs 与执行前参数渲染；
- 执行端 NLP 模式逐行将上下文传给 Midscene `aiAct(..., { context })`；YAML 模式由生成提示词注入 flow item 的 `context`（运行时以 yamlFlow 为准）；CODE 模式本期不做；
- 各链路保真：步骤气泡增删改随步骤移动；直接改文本 / 标准化 / NLP 优化 / 参数化按已确认策略迁移或保护；上下文变更不主动清缓存、不置录制脚本 STALE。

## 范围 (Scope)

### In Scope

- Flyway 迁移 `V20261221__add_case_step_contexts.sql`：`test_cases.step_contexts` LONGTEXT NULL；
- 后端：`StepContexts` 纯逻辑（校验/序列化/行匹配迁移）、`TestCase` 实体、创建/更新接口校验与迁移、批量标准化保护带 context 的行并重算索引、`refreshVariableRefs`、执行请求/Debug 请求组装、YAML 生成提示词注入；
- 执行引擎：`stepContexts` 四层同步（`TestCaseInput` / `QueueTask` / 作业 schema / `toQueueTask` / `worker`）、`renderTaskInput` 渲染上下文占位符、`runNlp` 逐行 `buildAiActOptions(dynamic, context)`；
- 前端：`BubbleStep.context`、`stepContexts` 纯工具与单测、`StepBubbles` 上下文入口（独立多行编辑、长度提示、变量联想、只读预览）、创建页步骤气泡入口、详情页同步与保存、优化工作台 sourceIndex 回挂、参数化工作台只读展示、YAML 生成携带 context。

### Out of Scope

- CODE 模式消费 context（`stp.ai` 等签名不变，录制脚本不写入 context）；
- 插件端编辑 context UI（导出用例无 context，可在平台详情页补配）；
- 服务端主动清理 Midscene 缓存（context 已参与 SDK 缓存键，修改后自然 miss 一次）；
- 步骤上下文进入执行报告/步骤文案展示。

## 影响 (Impact)

- **数据库**：`test_cases` 新增可空列 `step_contexts`，由 Flyway 启动自动迁移；
- **API**：`TestCase` 响应/请求新增 `stepContexts`（JSON 字符串）；`POST /cases`、`PUT /cases/{id}` 支持并校验；`POST /cases/nlp-to-yaml/stream` 可选接收 `stepContexts`；执行 / 调试请求新增步骤上下文；
- **执行镜像**：`execute-service/src/**` 有运行时逻辑改动（NLP 模式步骤上下文透传、参数渲染），需重建并发布新的执行引擎镜像，并同步本地 dist；
- **兼容性**：旧客户端 / 插件不传 `stepContexts` 保持原行为；旧用例更新 `nlp` 未带上下文时服务端按行匹配迁移。
