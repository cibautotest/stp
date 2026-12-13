# nlp-ai-parameterization Specification（增量）

## MODIFIED Requirements

### Requirement: 候选变量名带来源前缀

智能参数化 SHALL 使用带前缀的变量表：环境变量以 `env.` 开头（含 `baseUrl`），用例变量以 `case.` 开头。精确匹配、AI 语义映射、应用结果中的变量名 SHALL 保持该前缀。请求 SHALL 接受可选的 `caseVariables`（页面草稿的 JSON 字符串）。

#### Scenario: 精确匹配到环境变量
- **WHEN** 环境 `客户.姓名 = 张三`，NLP 含 `张三`
- **THEN** 候选变量为 `env.客户.姓名`，应用后文本为 `${env.客户.姓名}`

#### Scenario: 精确匹配到用例变量
- **WHEN** 用例变量 `订单.编号 = 1001`，NLP 含 `1001`
- **THEN** 候选变量为 `case.订单.编号`

### Requirement: 同一路径两边都有时必须选择

同一段文字的候选中同时存在 `case.P` 与 `env.P` 时，条目 SHALL 标记 `requireChoice = true` 且 `variable` 为空，SHALL NOT 预选任何一边；用户未选择而提交应用时，该文字 SHALL 保持原样。两边的值相同时 SHALL 同样处理。同一来源内部的同值多路径 SHALL 沿用既有的多候选与默认选中规则。

#### Scenario: 两边同路径
- **WHEN** 用例变量与环境变量都有 `客户.姓名 = 张三`，NLP 含 `张三`
- **THEN** 条目 `requireChoice = true`，候选为 `case.客户.姓名` 与 `env.客户.姓名`，没有选中项

#### Scenario: 未选择直接应用
- **WHEN** 用户不对该条目选择来源就点击应用
- **THEN** NLP 中的 `张三` 保持原样

#### Scenario: 选择后应用
- **WHEN** 用户选择 `case.客户.姓名` 后应用
- **THEN** 文本变为 `${case.客户.姓名}`

### Requirement: 新变量建议的去向与重名检查

新变量建议 SHALL 默认加到用例变量，并允许用户改为加到环境变量。建议的名字若与用例变量或环境变量的任一顶层名相同，或为保留名，SHALL 被拒绝。

#### Scenario: 与环境变量顶层名重复
- **WHEN** 环境有顶层变量 `mobile`，AI 建议新变量 `mobile`
- **THEN** 该建议被丢弃，原因为"变量已存在"

#### Scenario: 加到用例变量
- **WHEN** 用户确认把建议 `uploadFilePath` 加到用例变量
- **THEN** 页面草稿的用例变量中新增 `uploadFilePath`，来源记为手工，随用例保存后生效
