# Design: optimize-parameter-candidates

## 关键决策

### 1. 默认给最可能的结果，而不是只给建议

- 用户要的是"先给可能性最高的结果"，所以推测项直接替换进步骤文本；风险用状态表达：步骤标 `needs_confirmation` + issue"参数 ${x} 是推测结果，点击可更换"，气泡带"待确认"标记与暖色高亮
- 步骤原本是 `manual_review` 的保持不变（更严重的状态不被覆盖）
- 文本里已找不到出现位置的推测项无法替换，仍按原逻辑转成文字建议

### 2. 候选怎么排序：`NlpParameterizationService.rankOptions`

1. 模型选中的变量（`aiDecided`，来源 `ai`）
2. 模型在 `also` 里给出的其它变量（按模型顺序，最多 3 个；须存在、匹配变量路径、不与首选重复）
3. 规则兜底：同值的其它变量按路径浅 → 字典序（来源 `rule`）

- `also` 是提示词里新增的字段；模型没给时只剩 1 + 3，功能不依赖模型一定返回它
- `disambiguate`（同值多变量）类候选额外把原候选列表里 `also` 提到的变量提到前面

### 3. 返回结构

```json
{
  "guessedParameters": ["customer.name", "amount"],
  "candidates": [
    { "id": "customer.name|客户甲", "kind": "semantic", "text": "客户甲", "variable": "customer.name",
      "options": [ { "variable": "customer.name", "value": "客户甲", "source": "ai" }, … ] }
  ]
}
```

- 推测项按**变量**合并（`LinkedHashMap` putIfAbsent）：同一变量的多处替换，用户切换时一起换
- `appliedParameters` 只放精确匹配；推测项进 `guessedParameters`，二者不再混在一个列表里

### 4. 前端换绑是纯函数

- `rebindParameter(steps, from, to)`：只匹配完整的 `${name}`（不匹配转义的 `\${name}`，不把 `a` 匹配进 `a.b`）；清掉对应的推测 issue；没有其它 issue 时状态从 `needs_confirmation` 恢复为 `optimized`
- `rebindCandidate(candidates, from, to)`：`from === to` 表示确认当前推测（只标 `confirmed`）；换成候选里的其它项则把它提到第一位；自定义变量加到第一位，原选择留在后面可切回
- 组合式 `useParameterCandidates(steps)` 持有候选状态，创建页与详情页的优化弹窗共用；步骤列表由调用方持有，换绑直接改它，调用方的 NLP 文本随之同步

### 5. 下拉用 `el-popover` 而不是 `el-select`

- 需要"候选列表 + 末尾自定义输入 + 错误提示"三段结构，`el-select` 塞不下
- popover 挂到 body，样式不能 scoped：`StepBubbles.vue` 里单独一段非 scoped 的 `.param-pick` 样式
- 自定义变量名用 `isValidVariablePath` 校验（段之间 `.` 或 `[n]`，不能有空白和占位符符号），不合法时给出原因、不替换

## 实现落点

- 后端：`NlpOptimizeService.applyParameterization` → `NlpParameterizationService.rankOptions` → `optionsOf` 转成返回结构
- 前端：`StepBubbles.vue`（prop `picker`）← `useParameterCandidates` ← `NlpOptimizeDialog.vue` / `views/create/index.vue`

## 已知边界

- 推测项的"最可能结果"仍由模型决定，模型判断错时用户需要手动切换；候选里一定包含当前值，所以不会出现"换不回去"
- 换绑后不重新校验新变量是否真的适合该位置
