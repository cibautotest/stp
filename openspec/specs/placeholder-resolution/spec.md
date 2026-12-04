# placeholder-resolution Specification

## Purpose
定义用例脚本与登录方式中占位符的语法、参数值的解析优先级、执行引擎的渲染时机，以及供前端预览使用的占位符来源分析能力。

## Requirements

### Requirement: 占位符语法

占位符 SHALL 采用 `${name}` 形态，`name` 匹配 `^[A-Za-z_][A-Za-z0-9_]{0,30}$`；`$${name}` 为转义，输出字面量 `${name}` 且不参与解析。名称不合法的 `${...}` SHALL NOT 被识别为占位符，原样保留。占位符 SHALL NOT 支持函数或表达式。

#### Scenario: 基本替换
- **WHEN** 文本为 `输入 ${custName}`，`custName` 解析值为 `张三`
- **THEN** 渲染结果为 `输入 张三`

#### Scenario: 转义
- **WHEN** 文本为 `输入 $${custName}`
- **THEN** 渲染结果为 `输入 ${custName}`，不发生替换

#### Scenario: 名称不合法不识别
- **WHEN** 文本为 `${a b}` 或 `${1x}`
- **THEN** 渲染结果与原文相同，且不计入未解析占位符

### Requirement: 单遍替换

渲染 SHALL 为单遍、不递归：替换进去的参数值中若包含 `${...}` 形态的文本，SHALL NOT 再被解析。

#### Scenario: 参数值含占位符形态
- **WHEN** `a` 的值为 `${b}`，`b` 的值为 `x`，文本为 `${a}`
- **THEN** 渲染结果为 `${b}`

### Requirement: 参数值解析优先级

平台 SHALL 按以下顺序为每个占位符取值：执行请求中传入的值 → 环境变量 → 用例参数默认值。执行传入值中为 `null` 或空字符串的键视为未传入。环境变量 SHALL 对任意占位符名称生效，不要求用例声明。环境的 `baseUrl` 字段与 `variables.baseUrl` 合并后，以 `variables.baseUrl` 为准。

#### Scenario: 执行传入覆盖环境
- **WHEN** 用例默认 `张三`、环境变量 `李四`、请求传入 `王五`
- **THEN** 值为 `王五`，来源为"执行时传入"

#### Scenario: 环境覆盖默认值
- **WHEN** 用例默认 `张三`、环境变量 `李四`、请求未传入
- **THEN** 值为 `李四`，来源为"环境变量"

#### Scenario: 回退默认值
- **WHEN** 用例默认 `张三`、环境无该变量、请求未传入
- **THEN** 值为 `张三`，来源为"用例默认值"

#### Scenario: 请求传空视为未传
- **WHEN** 请求传入 `custName: ""`，环境变量 `李四`
- **THEN** 值为 `李四`，来源为"环境变量"

#### Scenario: 未声明参数引用环境变量
- **WHEN** 用例未声明 `adminUser`，环境变量 `adminUser = zhangsan`，文本含 `${adminUser}`
- **THEN** 值为 `zhangsan`

### Requirement: 未解析占位符不拦截执行

无任何来源的占位符 SHALL 原样保留在渲染结果中，执行 SHALL NOT 被拒绝；执行引擎 SHALL 记录告警日志列出未解析的名称。

#### Scenario: 带原文执行
- **WHEN** 文本含 `${nope}` 且无任何来源
- **THEN** 引擎以 `输入 ${nope}` 原文执行，并记录包含 `nope` 的告警

### Requirement: 执行引擎在入口统一渲染

执行引擎 SHALL 在执行入口使用平台下发的参数表，对 `nlp`、`yamlScript`、`script`、`targetUrl` 以及登录方式的 `loginUrl / username / password / stepsNlp / yamlScript` 进行渲染；未下发参数表时等价于现状。录制脚本生成 SHALL 使用渲染后的文本。

#### Scenario: 三种模式均渲染
- **WHEN** 分别以 NLP、YAML、CODE 模式执行含 `${custName}` 的用例，参数 `custName = 张三`
- **THEN** 大模型接收到的指令与执行的脚本中均为 `张三`

#### Scenario: 登录方式字段渲染
- **WHEN** 登录方式 `username = ${adminUser}`，参数 `adminUser = lisi`
- **THEN** 登录阶段以 `lisi` 登录

#### Scenario: 未下发参数
- **WHEN** 请求不带参数表
- **THEN** 引擎渲染结果与原文一致

### Requirement: 占位符来源分析接口

平台 SHALL 提供 `POST /api/platform/params/resolve`：接受 `projectId`（必填）、可选 `environmentId`（为空则不使用环境，SHALL NOT 回退项目级设置；非空必须属于该项目，否则返回 400）、可选声明参数列表、可选文本数组；返回每个占位符的值、来源与未解析名称。来源 SHALL 为 `override`、`env`、`default` 之一。

#### Scenario: 分析文本中的占位符
- **WHEN** 提交 `environmentId = UAT`（`variables = {"custName":"李四"}`）、声明参数 `custName` 默认值 `张三` 与文本 `输入 ${custName}`
- **THEN** 返回 `values.custName = "李四"`，`sources.custName = "env"`

#### Scenario: 未指定环境
- **WHEN** 提交时 `environmentId` 为空，声明参数 `custName` 默认值 `张三`
- **THEN** `values.custName = "张三"`，`sources.custName = "default"`，即使项目曾记录过环境也不使用

#### Scenario: 存在未解析占位符
- **WHEN** 文本含 `${nope}` 且无任何来源
- **THEN** `unresolved` 包含 `nope`

#### Scenario: 转义不计入
- **WHEN** 文本为 `$${custName}`
- **THEN** 返回结果中不包含 `custName`

#### Scenario: 项目不存在
- **WHEN** `projectId` 不存在
- **THEN** 返回 404
