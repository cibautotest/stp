# environment-variables Specification

## Purpose
定义环境变量的嵌套 JSON 存储模型、校验上限与前端双视图编辑要求。

## Requirements

### Requirement: 变量以嵌套 JSON 对象存储

环境变量 SHALL 存为单个嵌套 JSON 对象（`environments.variables`，列类型 `LONGTEXT`，上限 200000 字符）。顶层 SHALL 为对象（数组不允许）。叶子值 SHALL 保留用户写入的类型（字符串 / 数字 / 布尔），`null` SHALL 允许但视为无值。旧扁平对象 SHALL 视为合法嵌套对象，无需迁移。

#### Scenario: 嵌套对象与数组
- **WHEN** 用户提交 `{"贷款":[{"贷款编号":"1212","主贷人":{"姓名":"444"}}]}`
- **THEN** 保存成功，原样回读

#### Scenario: 顶层数组拒绝
- **WHEN** 用户提交 `[{"a":1}]`
- **THEN** 返回 400，错误信息说明顶层必须是对象

#### Scenario: 旧扁平数据兼容
- **WHEN** 环境变量为 `{"custName":"张三"}`
- **THEN** 保存与解析正常，`${custName}` 取值为 `张三`

### Requirement: key 命名与结构上限

变量 key SHALL NOT 包含 `.` `[` `]` `(` `)` `"` `'` `` ` `` `\` `$` `{` `}`，长度 SHALL 为 1~100 字符，允许中文、空格与全角括号。结构 SHALL 满足：叶子节点 ≤ 500、嵌套深度 ≤ 10、单数组长度 ≤ 200、单值长度 ≤ 1000 字符。数组 SHALL 为连续下标（禁稀疏）。

#### Scenario: 中文 key 与全角括号
- **WHEN** key 为 `贷款期限（月）`
- **THEN** 校验通过

#### Scenario: 半角括号拒绝
- **WHEN** key 为 `贷款(月)`
- **THEN** 校验失败并返回该 key 的具体错误

#### Scenario: 超限拒绝
- **WHEN** 叶子节点数超过 500 或嵌套深度超过 10
- **THEN** 返回 400 并说明超限维度

### Requirement: 变量描述字段废弃

平台 SHALL NOT 再读写环境变量描述（`variable_desc`），环境编辑器 SHALL NOT 提供描述列，AI 参数化 SHALL NOT 依赖描述。

#### Scenario: 保存环境不带描述
- **WHEN** 前端提交环境时不含 `variableDesc`
- **THEN** 保存成功且不影响任何功能
