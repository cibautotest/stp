# case-variables Specification

## Purpose
让每条用例拥有一套与环境变量同构的变量（嵌套 JSON），并通过 `case.` / `env.` 前缀与所选环境的变量区分引用。

## Requirements

### Requirement: 用例变量随用例保存

平台 SHALL 允许用例保存一份嵌套 JSON 变量（`caseVariables`），校验规则与上限与环境变量一致，另外顶层名 SHALL NOT 为 `case` 或 `env`。创建与更新接口 SHALL 接受可选的 `caseVariables`：不传表示不修改，传 `{}` 表示清空。

#### Scenario: 保存并读回
- **WHEN** 以 `caseVariables = {"订单":{"编号":"1001"}}` 保存用例
- **THEN** 读回的 `caseVariables` 为同一结构，`caseVariableSources` 中 `订单.编号` 记为手工

#### Scenario: 保留名被拒绝
- **WHEN** 以 `caseVariables = {"case":{"x":"1"}}` 保存用例
- **THEN** 返回 400，错误信息说明 `case` 是保留名

### Requirement: 用例变量页签随用例保存

创建页与用例详情页 SHALL 提供"用例变量"页签，包含列表视图、JSON 视图、导入与导出，能力与环境变量一致。变量的修改 SHALL 先保留在页面草稿中，随用例保存一并提交；页签 SHALL 显示本用例内对每个变量的引用数。

#### Scenario: 导入后未保存
- **WHEN** 用户在用例变量页签导入文件后关闭页面且未点保存
- **THEN** 服务端的用例变量保持不变

#### Scenario: 引用数
- **WHEN** 用例描述含 `${case.订单.编号}` 两处
- **THEN** 页签中 `订单.编号` 一行显示引用数 2

### Requirement: 保留名

环境变量与用例变量的顶层名 SHALL NOT 为 `case` 或 `env`，违反时返回 400。仅当 `case.` 或 `env.` 之后还有内容时才视为前缀，单独的 `${case}`、`${env}` 按不带前缀的环境变量引用处理。

#### Scenario: 环境里使用保留名
- **WHEN** 以 `variables = {"env":{"a":"1"}}` 保存环境
- **THEN** 返回 400，错误信息说明 `env` 是保留名

### Requirement: 联想区分两套变量

在用例的编辑器与输入框中输入 `${` 后，联想列表 SHALL 同时列出用例变量与所选环境的变量，每项标注"用例变量"或"环境变量"；只存在其中一套时只列那一套。选中后插入的路径 SHALL 带对应前缀。全景选择器 SHALL 同样标注来源。

#### Scenario: 两套都有
- **WHEN** 用例变量有 `订单.编号`、所选环境有 `baseUrl`，用户输入 `${`
- **THEN** 候选包含标注"用例变量"的 `订单` 与标注"环境变量"的 `baseUrl`，选中后者插入 `${env.baseUrl}`

#### Scenario: 继续逐级补全
- **WHEN** 文本为 `${case.订单.` 且用户触发补全
- **THEN** 候选为 `编号`，选中后为 `${case.订单.编号}`

### Requirement: 登录方式字段只列环境变量

登录方式字段的联想与全景选择器 SHALL 只列出环境变量，不带 `case.` 前缀。

#### Scenario: 登录方式里出现用例变量引用
- **WHEN** 登录方式的用户名填写为 `${case.订单.编号}`
- **THEN** 输入框标黄并提示"登录方式只能引用环境变量"，可以保存
