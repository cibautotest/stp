# Test Cases: optimize-parameter-candidates

## 单元测试（红 → 绿）

| 用例 | 位置 | 覆盖点 |
|---|---|---|
| semanticAlternatives | `backend/.../service/NlpParameterizationServiceTest.java` | 模型 `also` 被解析为候选，保持顺序 |
| rankOptionsAmbiguous | 同上 | 同值多变量：首选 > 其它可能 > 规则兜底 |
| rankOptionsSemantic | 同上 | 语义推测的候选排序 |
| ambiguousItemAppliedAsGuess | `backend/.../service/NlpOptimizeServiceTest.java` | 同值多变量项被应用并进 `guessedParameters`，步骤待确认 |
| semanticItemAppliedAsGuess | 同上 | 语义项被应用 |
| guessWithoutOccurrenceStaysSuggestion | 同上 | 无出现位置时保持为建议 |
| `parameterCandidates.test.ts` 14 例 | `frontend/src/utils/parameterCandidates.test.ts` | 完整 token 匹配、跳过转义、清除推测 issue、状态恢复、候选更新、自定义、路径校验 |

## 浏览器实测（真实 Chrome；优化接口用模拟响应，模型额度耗尽）

模拟结果：4 步，`${baseUrl}` 精确匹配，`${customer.name}` 与 `${amount}` 为推测项；`customer.name` 的候选为 `customer.name(当前) > customer.shortName(模型判断) > backup.contact(规则推荐)`。

| 编号 | 步骤 / 输入 | 预期 | 结果 |
|---|---|---|---|
| D1 | 打开"AI 优化" | 第 2、4 步已替换为 `${customer.name}` / `${amount}`，标"待确认"，带推测提示；精确匹配项不带暖色；说明区有"待确认参数" | 通过 |
| D2 | 点击 `${customer.name}` | 下拉三项按 当前 > 模型判断 > 规则推荐 排序；末栏为自定义输入 | 通过 |
| D3 | 选第二项 | 步骤变为 `${customer.shortName}`，不再"待确认" | 通过 |
| D4 | 自定义输入 `a b` 并确定 | 提示"变量名只能包含…"，不替换 | 通过 |
| D4 | 自定义输入 `my.custom_var[0]` 并确定 | 替换成功 | 通过 |
| D5 | 点"应用到测试描述" | 描述变为 4 行，含 `${my.custom_var[0]}` | 通过 |

未覆盖：创建页优化弹窗的同一交互（与详情页共用组件，仅做了类型检查与单测）；真实模型返回的 `also`。
