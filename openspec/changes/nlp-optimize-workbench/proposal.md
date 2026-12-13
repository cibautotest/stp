# Proposal: nlp-optimize-workbench

## 为什么改

- 现在的「AI 优化」是一次同步请求：`POST /api/platform/nlp/optimize` 走非流式 `aiClient.complete`，思考型模型要 20~60 秒才返回；前端除了「已等待 N 秒」没有任何反馈（创建页 `views/create/index.vue:101-108`、详情页 `components/common/NlpOptimizeDialog.vue:18-22`），用户在这几十秒里完全不知道 AI 在做什么。
- 参数化能力（环境变量 → `${变量}`）后端早已完整（`/parameterize/stream` + `/parameterize/apply`），但**前端零调用**；现有 UI 把「优化结果 / 参数候选 / 替换预览」拆在三个入口（`NlpOptimizeDialog`、`OptimizeNotes`、`ResolvedPreview`），用户无法一边看 AI 在干什么、一边决定把哪些取值换成变量。
- 用户诉求（原话）：「分为左中右三栏。左边栏显示 AI 思考过程，使用 SSE 做交互。第二个栏做变量替换的预览，由用户选择推荐的变量替换是否生效。右边栏展示优化后的步骤以及变量替换的结果，注意一开始不要直接把描述中的值替换为变量，需要用户在中间栏点击生效后右边实时做变量的替换。并且还要支持撤销替换。」

## 改什么

1. **后端新增流式优化端点** `POST /api/platform/nlp/optimize/stream`（SSE），一条流串完：
   `started → stage(exact) → stage(rewrite) → reasoning* → steps → stage(parameterize) → complete{result, proposal, optimizeId}`。
   `NlpOptimizeService` 抽出带回调的实现，同步 `optimize()` 委托同一份逻辑，语义不变。
2. **优化不再自动参数化**：流式路径只做步骤改写，取值保持原值；参数候选作为独立的 `proposal` 返回（对**优化后的 nlp** 做本地精确扫描，毫秒级、不调模型），由用户在中栏决定是否生效。
3. **前端新增三栏工作台** `components/common/NlpOptimizeWorkbench.vue`（全屏 `el-dialog`）：
   - 左栏：阶段进度（exact / 步骤改写 / 参数化 + 耗时）+ 流式 reasoning markdown；
   - 中栏：按「值」聚合的参数候选卡片（值、推荐变量、影响行数、精确/AI 推测标签、换绑下拉、单项开关、顶部「全部生效 / 全部撤销」）；
   - 右栏：优化后步骤（`StepBubbles`，可编辑）+ 已生效替换的实时结果。
4. **替换 = `baseNlp + enabled[]` 重算**：点生效立即在右栏替换，撤销三入口（卡片关开关 / 撤销上一步 / 全部撤销）操作同一数组；替换在前端本地用 `replaceLiteralWithPlaceholder` 计算，零网络往返。
5. **创建页与详情页接入同一组件**，下线创建页行内结果区与详情页 720px 弹窗；「应用」只写回页面草稿，落库仍由页面保存/创建按钮决定；采纳统计（`optimizeId` + `apply/discard`）保留。

## 影响范围

- 后端：`NlpOptimizeController`（新增 `/optimize/stream`）、`NlpOptimizeService`（抽 `optimizeStreaming` + `StreamSink`）、`NlpParameterizationService`（新增 `localPropose` 只做本地精确匹配）、新增 `model/NlpOptimizeStreamResult`。
- 前端：新增 `components/common/NlpOptimizeWorkbench.vue`、`api/nlp.ts` 的 `streamOptimize`、`utils/sseStream.ts`、`utils/optimizeReplacement.ts`；改 `views/create/index.vue`、`views/detail/index.vue`；删 `components/common/NlpOptimizeDialog.vue`。
- 无数据库、执行引擎、Chrome 插件改动；同步 `/nlp/optimize` 保留不动（创建时的 rewrite 前置优化继续用它）。

## 不做什么

- 不改用例管理列表页（`views/cases/index.vue`）的「标准化存量用例」批量操作。
- 不做"一条候选只替换某几处出现"（出现处级勾选），统一按「值」聚合。
- 不在工作台内改执行环境以外的用例字段，不自动保存落库。
- 不重写已有的 `streamNlpToYaml` / `streamRootCauseAnalysis` 的 SSE 解析（新代码用新工具函数，旧的不动）。
