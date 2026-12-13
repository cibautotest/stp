# Proposal: optimize-parameter-candidates

## 为什么改

- 详情页"AI 参数化"换成"AI 优化"（`case-detail-run-log`）后有一个能力回退：统一优化服务只自动应用**精确匹配**的参数化；"同值多变量"与"语义推测"两类候选被压成一句文字建议，用户要在气泡里手写 `${变量名}`。而旧弹窗至少能点选
- 用户诉求（原话）："这个为什么不能先提供一个可能性最高的结果呢？然后用户可以点击，弹出下拉框，按可能性从高到低给出其他可能的结果。如果都不行，用户也可以自定义输入"
- 确认的默认行为："大致按 a 走，但是点一下会弹出下拉框（按可能性排序，最后是用户自定义）"

## 改什么

1. **后端 `full` 模式直接应用推测结果**：同值多变量 / 语义推测的候选用**最可能的一个**替换进步骤，步骤标 `needs_confirmation`，附 issue"参数 ${x} 是推测结果，点击可更换"
2. **后端返回按可能性排序的候选**：`NlpOptimizeResult` 新增 `guessedParameters` 与 `candidates[]`（每项含 `variable` 当前应用值与 `options[]`）。排序：模型判断 > 模型给出的其它可能 > 规则兜底（路径浅的优先，其次字典序）
3. **模型提示词增加 `also`**：模型在给出首选变量时同时给出最多 3 个其它可能的变量（按可能性排序）
4. **前端点击换绑**：气泡里的推测参数带暖色高亮和下拉箭头，点击弹出候选下拉（当前 → 其它候选 → 自定义输入）；换绑时所有步骤里的同名变量一起换，并清除对应的"推测结果"提示
5. **说明区**：新增"待确认参数"说明；摘要追加"推测参数化 N 项（请确认）"

## 影响范围

- 后端：`NlpOptimizeService`（`applyExactParameterization` → `applyParameterization`）、`NlpParameterizationService`（`Item.alternatives / aiDecided`、`RankedOption`、`rankOptions`、提示词 `also`）、`NlpOptimizeResult`（`Candidate` / `Option`）
- 前端：`api/nlp.ts`、新增 `utils/parameterCandidates.ts` 与 `composables/useParameterCandidates.ts`、`StepBubbles.vue`、`OptimizeNotes.vue`、`NlpOptimizeDialog.vue`、`views/create/index.vue`
- 无引擎、数据库、插件改动；`rewrite` 模式不受影响

## 不做什么

- 不恢复旧的参数化弹窗与旧接口的前端代码
- 不做"一个字面量同时匹配多个变量时让用户多选"
- 不记住用户对某个字面量做过的选择
