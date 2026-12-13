# variable-usage Specification（增量）

## MODIFIED Requirements

### Requirement: 引用与环境无关

变量引用 SHALL 只按占位符原文匹配。环境变量的引用统计 SHALL 只计入 `env.` 前缀与不带前缀的引用，SHALL NOT 计入 `case.` 前缀的引用。

#### Scenario: 用例引用用例变量
- **WHEN** 用例 NLP 含 `${case.客户.姓名}`，环境也有 `客户.姓名`
- **THEN** 环境编辑器里 `客户.姓名` 的引用数为 0

#### Scenario: 用例引用环境变量
- **WHEN** 用例 NLP 含 `${env.客户.姓名}` 与 `${baseUrl}`
- **THEN** 环境编辑器里 `客户.姓名`、`baseUrl` 各显示 1 处引用
