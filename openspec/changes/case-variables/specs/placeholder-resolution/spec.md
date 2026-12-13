# placeholder-resolution Specification（增量）

## MODIFIED Requirements

### Requirement: 参数值解析优先级

平台 SHALL 按占位符写法决定取值来源：

- `${case.P}`：执行请求传入（键 `case.P`）→ 用例变量 `P`；
- `${env.P}`：执行请求传入（键 `env.P`）→ 环境变量 `P`；
- `${P}`（不带前缀）：执行请求传入（键 `P`）→ 环境变量 `P`，SHALL NOT 回退到用例变量。

执行传入值为 `null` 或空字符串视为未传。下发给执行引擎的参数表 SHALL 以占位符原文为键。来源 SHALL 为 `override`、`env`、`case` 之一。

#### Scenario: 用例变量命中
- **WHEN** 用例变量 `订单.编号 = 1001`，文本为 `输入 ${case.订单.编号}`
- **THEN** 值为 `1001`，来源为 `case`

#### Scenario: 两边同路径各取各的
- **WHEN** 用例变量 `客户.姓名 = 张三`，环境变量 `客户.姓名 = 李四`，文本为 `${case.客户.姓名} / ${env.客户.姓名}`
- **THEN** 渲染结果为 `张三 / 李四`

#### Scenario: 不带前缀不回退
- **WHEN** 用例变量 `订单.编号 = 1001`，环境无该变量，文本为 `输入 ${订单.编号}`
- **THEN** 该占位符计入未解析，且 `suggestions` 给出 `case.订单.编号`

#### Scenario: 执行传入覆盖用例变量
- **WHEN** 执行请求传 `case.订单.编号 = 2002`
- **THEN** 本次执行使用 `2002`，来源为 `override`

#### Scenario: 用例未选环境
- **WHEN** 用例未设置环境，文本为 `${env.a} ${case.b}`，用例变量 `b = 1`
- **THEN** `env.a` 未解析，`case.b` 值为 `1`

### Requirement: 未解析占位符不拦截执行

维持现状：无任何来源的占位符原样保留，执行 SHALL NOT 被拒绝。

#### Scenario: 登录方式引用用例变量
- **WHEN** 登录方式用户名为 `${case.订单.编号}`
- **THEN** 下发给引擎的内容为 `$${case.订单.编号}`，引擎输出字面量 `${case.订单.编号}`，日志记录未解析
