# case-parameters Specification

## Purpose
让用例能够把测试数据声明为参数：用例级参数定义与脚本分离，脚本中以占位符引用，为多环境执行与后续数据驱动提供基础。

## Requirements

### Requirement: 用例可声明参数列表

平台 SHALL 允许用例保存一个参数列表，每个参数包含 `name`、`defaultValue`（可空）、`desc`（可空），值类型仅为字符串。未声明参数的用例 `params` 为空，行为与现状一致。

#### Scenario: 保存带参数的用例
- **WHEN** 创建或更新用例时提交 `params = [{name:"custName", defaultValue:"张三", desc:"客户姓名"}]`
- **THEN** 用例保存成功，再次查询时返回相同的参数列表

#### Scenario: 未声明参数
- **WHEN** 创建用例时未提交 `params`
- **THEN** 用例保存成功，查询结果中 `params` 为空或空数组

### Requirement: 参数名称校验

平台 SHALL 校验每个参数：`name` 必须匹配 `^[A-Za-z_][A-Za-z0-9_]{0,30}$`，同一用例内名称唯一且比较大小写敏感；`defaultValue` 长度不超过 1000，`desc` 长度不超过 200。校验失败返回 400 并指明出错的参数。

#### Scenario: 名称非法
- **WHEN** 提交参数名 `1abc`
- **THEN** 返回 400，错误信息包含参数名

#### Scenario: 名称重复
- **WHEN** 同一用例提交两个参数名均为 `id`
- **THEN** 返回 400，错误信息提示名称重复

#### Scenario: 大小写不同视为不同参数
- **WHEN** 同一用例提交参数名 `Name` 与 `name`
- **THEN** 保存成功，两者视为不同参数

#### Scenario: 全空参数行被忽略
- **WHEN** 提交 `params = [{name:"",defaultValue:"",desc:""},{name:"testname",defaultValue:"x",desc:""}]`（界面上"新增参数"后未填的占位行）
- **THEN** 保存成功，该全空行不参与校验也不落库，参数列表只有 `testname`

#### Scenario: 名称为空但填了值
- **WHEN** 提交参数 `{name:"",defaultValue:"1",desc:""}`
- **THEN** 返回 400，错误信息提示参数名不合法

### Requirement: 脚本中的占位符不要求用例声明

平台 SHALL 允许脚本引用未在用例参数列表中声明的占位符名称（用于引用环境变量），保存时不因此拒绝。

#### Scenario: 引用未声明的参数
- **WHEN** 用例 NLP 为 `输入 ${baseUrl}/order` 且参数列表为空
- **THEN** 保存成功

### Requirement: AI 生成脚本时保留占位符

平台在把 NLP 转换为 YAML、以及标准化 NLP 时，SHALL 保持输入中 `${name}` 形态的占位符原样不变，不得改写、翻译或替换为具体值。

#### Scenario: 生成 YAML
- **WHEN** 输入步骤 `在客户姓名输入框中输入 ${custName}` 并请求生成 YAML
- **THEN** 生成的 YAML 中对应步骤的文本仍包含 `${custName}`

#### Scenario: 标准化 NLP
- **WHEN** 输入 `打开 ${baseUrl} 然后输入 ${custName}` 并请求标准化
- **THEN** 输出的每一行中 `${baseUrl}` 与 `${custName}` 均完整保留
