# Design: nlp-parameterize-workbench

## 1. 复用与边界

后端两个既有接口刚好对应两个阶段，不需要新端点：

| 阶段 | 接口 | 返回/事件 |
|---|---|---|
| 进入即精确匹配 | `POST /api/platform/parameterize/propose/local` | `Proposal{items, newVariables, environmentId, environmentName}`，纯本地、毫秒级 |
| 点「AI 解析参数化」 | `POST /api/platform/parameterize/stream` | `started → exact → variables → reasoning* → ai → complete(Proposal)` |

`exact` 事件在 AI 解析阶段会重复推一次本地匹配结果（服务端实现如此），前端**忽略它**，保留用户已勾选状态。

替换一律在**前端本地**算：`utils/optimizeReplacement.ts` 的 `applyReplacements(base, cfgs)`（值长度降序、字母数字边界、已是 `${}` 不动），
因此不需要 `/parameterize/apply`，也不需要 occurrence 下标（下标会随文本变化失效）。

## 2. 三栏结构

```
┌──────────────┬─────────────────────┬──────────────────────┐
│ AI 解析       │ 参数化结果            │ 替换后预览             │
│ 阶段: 精确匹配 │ [x] 13800138000 →   │ 打开页面… ${客户.账号}… │
│      AI 解析  │     客户.手机号 精确  │ …                     │
│ [AI 解析参数化]│ [ ] 张三 → 客户.姓名  │ 已替换 3/5 处          │
│ reasoning…   │        AI 解析        │                       │
└──────────────┴─────────────────────┴──────────────────────┘
```

- 左栏：阶段行（本地精确匹配 / AI 解析参数化）+ reasoning 滚动区（自动贴底，用户上翻暂停跟随，逻辑与 AI 优化工作台一致）+ 失败红字与重试。
- 中栏：候选卡按「值」聚合（同一取值可能出现在多行），`kind` 区分 `精确匹配` / `AI 解析`；卡上 `el-select` 换绑同值其它候选变量（`candidates` + `alternatives`）。
- 右栏：只读 `PlaceholderEditor`（`readonly`），内容 = `applyReplacements(baseNlp, enabled)`。

## 3. 默认勾选与采纳

| 项 | 默认 | 理由 |
|---|---|---|
| 精确匹配 | **勾选** | 取值与环境变量逐字相等，替换可逆且无歧义 |
| AI 解析 | **不勾选** | 语义推测可能改错业务含义，必须人工确认 |

- 「全部生效」= 所有卡片（含 AI 解析）；「全部撤销」= 清空。
- 点「采纳」→ emit `adopt({ nlp })`，只写回页面草稿：
  - 创建页：`nlpInstruction = nlp`，若步骤气泡正显示则用 `stepsFromText(nlp, steps)` 重建，避免 `stepsToNlp` 把旧文本带进创建请求；
  - 详情页：`nlpText = nlp`，既有 watcher 会重建气泡并 `saveCaseSteps`，落库仍由页面「保存」完成。
- 未采纳直接关闭 → 二次确认（参数化没有 `optimizeId`，不涉及采纳率统计）。

## 4. 环境与空态

- 未选执行环境：中栏空态 + 内联 `EnvironmentSelect`（写回同一份草稿环境），不请求接口；左栏「AI 解析参数化」禁用。
- 环境无变量或无命中：中栏提示"当前环境的变量中没有出现在描述里的取值"，AI 解析按钮仍可点（可能找出语义匹配）。
- 换环境：重新拉一次 `propose/local`（不调模型），清空勾选。

## 5. 纯逻辑与单测

`utils/parameterizeCards.ts`（不依赖组件）：

- `toParamCards(items)`：过滤空值/无出现处的项，`kind` 归一化为 `exact | ai`，聚合影响处数与行预览，候选去重；
- `exactSelections(cards)`：默认勾选集合；
- `mergeSelections(cards, previous)`：AI 解析结果合并时保留仍存在的勾选项（按取值对齐），消失的丢弃、新出现的不自动勾选。

前端单测覆盖以上三点；组件交互（流式、勾选、采纳）靠类型检查 + 构建 + 人工点验。
