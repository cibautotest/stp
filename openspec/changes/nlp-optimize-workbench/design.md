# Design: nlp-optimize-workbench

## 1. 问题与技术约束（基于代码现状）

| 现状 | 证据 |
|---|---|
| AI 优化是同步非流式，一次 `complete` 拿全量 JSON | `NlpOptimizeService.java:133` |
| AI 客户端本身支持流式（`reasoning_content` + `content` 增量） | `ParameterizationAiClient.java:81-133` |
| 变量候选与替换后端已就绪，前端零调用 | `ParameterizationController.java:67-149` |
| 候选的 `Occurrence` 记「第几行 + 该行第几次出现」 | `NlpParameterizationService.java:66-76` |
| 三维栏布局已有实现可参照 | `AiScriptGeneratorDialog.vue:10-42,110` |

**核心矛盾**：现有 `full` 模式会**自动**把精确匹配的取值替换成 `${变量}`（`applyParameterization`）。新交互要求"一开始不替换，用户点了才替换"，因此流式路径必须跳过自动参数化，只把候选交出去。

**第二个矛盾**：候选是对**原始 NLP** 扫描的（`exactSpans(nlp, vars)`），而右栏放的是模型**改写后**的步骤文本，行号与片段位置对不上。因此参数候选必须对**优化后的 nlp** 重新扫描。

## 2. 后端方案

### 2.1 一条流，阶段化事件

```
event: started      data: "AI optimization started"
event: stage        data: {"stage":"exact","elapsedMs":12,"itemCount":3}        // 毫秒级，先把中栏填上
event: stage        data: {"stage":"rewrite","elapsedMs":15,"lines":6}
event: reasoning    data: {"delta":"..."}                                        // 模型思考增量（左栏）
event: steps        data: NlpOptimizeResult                                      // 右栏：优化后步骤（值保持原样）
event: stage        data: {"stage":"parameterize","elapsedMs":21}
event: parameterize data: {items, newVariables, environmentId, environmentName}   // 中栏：权威候选
event: complete     data: {result, proposal, optimizeId}
event: error        data: "错误文案"
event: ping         data: "keepalive"                                            // 10s 心跳
```

理由：exact 阶段毫秒级完成，用户在模型思考期间就有可操作的内容；`steps` 与 `parameterize` 分开推，右栏不必等参数扫描。

### 2.2 `NlpOptimizeService` 改造（不复制逻辑）

```java
public interface StreamSink { void event(String name, Object data); }

NlpOptimizeResult optimize(nlp, projectId, environmentId, mode)          // 原有语义不变，走 prepare / fetchContent / build 三段
NlpOptimizeService.StreamResult optimizeStreaming(nlp, projectId, environmentId, mode, sink)
```

实现为三个私有方法（逻辑只留一份）：`prepare`（校验 + 拆行 + 透传标记 + 环境解析 + `stage(exact)` 事件）、
`fetchContent`（有 sink 走 `aiClient.stream`，否则 `aiClient.complete`）、`build`（模型输出 → 结构化步骤）。

**关键决策**：流式路径**不调用** `applyParameterization`，右栏永远是"模型改写后、未替换变量"的文本；参数化只以 `proposal` 形式返回。同步 `full` 模式行为保持原样（API 兼容）。

返回类型放在 `NlpOptimizeService` 内嵌（`StreamResult`）而非 `model/` 包：它的字段含 `NlpParameterizationService.Proposal`，放到 model 包会让 model 反向依赖 service。

### 2.3 候选扫描（`NlpParameterizationService.localPropose`）

新增只做本地精确匹配的公开方法（不调模型）：

```java
public Proposal localPropose(String nlp, Map<String,String> vars) {
    Proposal p = new Proposal();
    if (nlp == null || nlp.isEmpty() || vars == null || vars.isEmpty()) return p;
    p.setItems(localItems(nlp, exactSpans(nlp, vars)));
    return p;
}
```

- `stage(exact)` 用**原始 nlp** 扫一次（预览）；
- `parameterize` 用**优化后 nlp**（`joinInstructions(steps)`）扫一次（权威）。

前端以最后一次为准；卡片状态按「值」聚合，两次结果中同值的卡片状态可平滑继承。

换环境后的「重新识别变量」走新增的 `POST /api/platform/parameterize/propose/local`（不调模型，毫秒级）；
不直接复用 `propose`，因为它含 AI 语义补充；也没有给 `propose` 加 `localOnly` 查询参数——那会改动既有接口签名并波及已有单测。

AI 语义补充不在主流程内，中栏「AI 深度识别」按钮单独调已有的 `POST /parameterize/stream`。

### 2.4 采纳统计不断链

`complete` 前由 Controller 调 `nlpOptimizeStatsService.recordShown(result, source, userId, projectId, costMs)`，把 `optimizeId` 塞进 `result` 与 `complete` 负载，前端「应用 / 放弃」照旧上报。

## 3. 前端方案

### 3.1 组件结构

```
components/common/NlpOptimizeWorkbench.vue     全屏 el-dialog + 三栏 grid
  ├─ 左栏  .stage-progress + .reasoning-markdown（复用 AiScriptGeneratorDialog 的渲染）
  ├─ 中栏  候选卡片列表（按值聚合）+ 全部生效/全部撤销 + AI 深度识别
  └─ 右栏  StepBubbles（可编辑）+ 顶部 撤销上一步/全部撤销 + 底部 应用
```

三栏用 `grid-template-columns: 320px minmax(0,1fr) minmax(0,1.2fr)`；宽度 <1100px 时折为单列（与 `AiScriptGeneratorDialog` 同一降级策略）。

### 3.2 替换状态模型

```ts
baseNlp: string                      // 右栏基线：模型优化后 nlp；用户手改后更新
enabled: { literal: string; variable: string; source: 'exact' | 'ai' }[]
rendered = 按 literal.length 降序遍历 enabled，依次 replaceLiteralWithPlaceholder(baseNlp, literal, variable)
```

- 撤销三入口操作**同一数组**：卡片关开关 / 撤销上一步（pop 末项）/ 全部撤销（清空）→ 立即重算。
- 值长度降序防止短值是长值子串时先替换造成污染。
- 替换用 `utils/placeholder.ts:67` 的 `replaceLiteralWithPlaceholder`（字母数字边界、已是 `${}` 的位置不动、已有单测）。
- **替换生效期间右栏只读**：此时显示的是带 `${}` 的文本，允许编辑会把占位符写进基线，导致撤销失效。要改步骤先「全部撤销」，或应用后在页面的普通气泡编辑器里改。平息期（无替换）编辑照旧写回基线。

### 3.3 中栏卡片

```ts
interface ReplaceCard {
  literal: string            // 原文取值
  variable: string           // 推荐变量路径
  kind: 'exact' | 'ai'       // 精确匹配 / AI 推测
  occurrences: number        // 影响处数
  lines: number[]            // 影响行号（展开看）
  options: RankedOption[]    // 换绑候选（复用 /parameterize 的 rankOptions 结果）
  enabled: boolean
}
```

- 按 `literal` 去重聚合；同值多变量时卡片给下拉换绑（复用 `useParameterCandidates` 的候选排序）。
- 「全部生效」包含 AI 推测项（用户明确要求）；AI 项在卡片上标 `AI 推测` 便于区分。
- 用例未选执行环境时中栏空态 + 内联 `EnvironmentSelect`，选完点「重新识别变量」只重跑本地扫描。

### 3.4 失败与降级

| 情况 | 表现 |
|---|---|
| exact 已到、rewrite 失败 | 中栏候选保留；右栏退回原文并标「未优化」；左栏红字错误 + 重试 |
| 流中断 | 提示连接中断，保留已收到的 reasoning 与阶段；无 steps 时只给重试 |
| 整体失败 | 工作台不关闭 |

绝不把未优化文本当优化结果静默写回；用户显式点「用原文继续」才允许右栏使用原文。

### 3.5 写回

「应用」只写回页面草稿：创建页 `nlpInstruction` + steps；详情页 `nlpText` + `steps` + `saveCaseSteps`。有未应用变更时关闭弹二次确认并上报 `discard`；应用时上报 `apply` + `finalNlp`。

**应用 = 用户已确认**：写回前统一走 `stepBubbles.confirmSteps(steps)` —— 状态归为 `optimized`、清空 `issues`。
否则模型报的错误（如"批量填写步骤不符合语法，已保留原步骤"）会跟着气泡一路带到详情页继续标红，
而用户点「应用」本身就表示逐条看过并接受了。工作台内（应用前）仍保留原始状态与提示条，方便检查。

### 3.6 步骤拆分的容错（"长段落没有被拆开"的修复）

现象：模型对一段长描述只回一条步骤，或者整行回退成原文（后端日志 `steps=1, manualReview=1`）。
根因是**一个坏步骤会让整行回退**，叠加 `sourceIndex` 解析过于严格：

1. `parseSteps` 原来直接丢弃 `sourceIndex <= 0` 的步骤；模型把编号写成自己输出的步骤序号（1..N）或不填时，这行就没有任何可用步骤 → 整行回退原文（长段落看起来"没被拆分"）。
2. `buildStepsFromRaw` 里只要**任意一条**步骤是空指令，整行就回退原文，其它已经拆好的步骤全部作废。

修复（不改提示词主规则，只加约束与容错）：

- **user prompt 明确编号语义**：输出「共 N 条原始步骤；sourceIndex 必须是原始行号；一条拆成多条时都填同一个行号；steps 条数可以多于原始步骤条数」。
- **单行输入容忍异常编号**：只有一行要优化时，编号落不到任何行的步骤一律归到该行（多行输入仍丢弃并 `log.warn`）。
- **空指令只丢该步**：过滤空指令后若仍有有效步骤就继续使用；只有全部为空才回退原文。
- **排障可见**：formFill 不合规 / 上传步骤无法规范化 / 编号异常从 `log.debug` 升为 `log.warn`（带行号）；前端右栏顶部对 `manual_review` 步骤显示提示条，不再只藏在气泡 tooltip 里。

**第二轮（真实案例）**：用户输入一整段"输入用户名…用例名称框输入…用例编号输入框输入…测试指令（NLP）输入框输入…"
后报「批量填写步骤不符合语法，已保留原步骤」。日志抓到模型实际输出：

```
批量填写：输入用例名称框=00000000003；输入用例编号输入框=TEST-MAIN-002；输入测试指令（NLP）输入框=跳转到百度；输入用例描述输入框=testtesttest
```

模型只是**漏了方括号**，`normalizeLenient` 本来能救，但它的"没有方括号时字段名里出现动作词就拒绝"启发式把
`用例编号输入框` / `测试指令（NLP）输入框` 里的「输入」当成了动作词 → 整行回退。

修法：判动作词前先剥掉字段名结尾的界面名词（`输入框 / 输入栏 / 文本框 / 文本域 / 选择框 / 下拉框 / 控件 / 区域 / 框`）；
同时把真正的风险换成取值侧判断 —— 没有方括号时，取值里再冒出「动作 + 等号」说明分隔符丢了、多个字段被塞进同一个值，
这时仍返回 null 不替模型切分。

## 4. 验证策略

- 后端：JUnit 测 `optimizeStreaming` 的事件顺序（exact → rewrite → reasoning → steps → parameterize）与"流式结果不自动参数化"；`localPropose` 对优化后文本的命中。
- 前端：Vitest 测替换重算（`optimizeReplacement.ts`）：单项生效、撤销、全部撤销、值长度降序、已是占位符不动。
- 全流程：`mvn compile` + `npm run build`/`read_lints` + PowerShell 实测 SSE 事件序列。
