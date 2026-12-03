## Purpose

定义移除用例参数（`test_cases.params`）后变量来源收敛到环境变量的规则，以及 AI 参数化改为纯路径依赖后的行为。

## REMOVED Requirements

### Requirement: 用例参数默认值层

用例级参数声明（名称 / 默认值 / 描述）及其在解析中的"默认值"层级 SHALL 移除。`test_cases.params` 列 SHALL 保留于数据库但停止读写。`/api/platform/params/resolve` SHALL NOT 再接受 `params` 字段。

#### Scenario: 未设置环境的占位符
- **WHEN** 用例未设置环境且脚本含 `${custName}`
- **THEN** 该占位符计入未解析，执行时原样输出（不再回退用例默认值）

#### Scenario: 保存用例忽略 params
- **WHEN** 请求体携带 `params` 字段
- **THEN** 平台忽略该字段，不落库、不报错

## ADDED Requirements

### Requirement: 执行传入覆盖保留

执行接口 SHALL 继续接受 `params` 覆盖表（key 为变量路径），优先级高于环境变量；空串或 `null` 视为未传。

#### Scenario: 临时改参
- **WHEN** 环境变量 `贷款[0].贷款编号 = 1212`，执行请求传 `贷款[0].贷款编号 = 9999`
- **THEN** 本次执行使用 `9999`

### Requirement: AI 参数化纯路径化

AI 参数化 SHALL 不再依赖变量描述，改为以变量路径作为语义线索。发给 AI 的变量清单 SHALL 对数组折叠为第 1 组；本地精确匹配 SHALL 使用全量变量表（不剪枝）。AI 输出的路径 SHALL 以 `[*]` 模式匹配校验，允许输出任意合法下标。

#### Scenario: 数组折叠
- **WHEN** 环境含 `贷款[0].*` 与 `贷款[1].*`
- **THEN** 发给 AI 的清单只含 `贷款[0].*`，并附带"数组元素同构"的说明

#### Scenario: 允许输出第二组下标
- **WHEN** AI 返回 `贷款[1].贷款编号` 而清单只含 `贷款[0].贷款编号`
- **THEN** 校验通过（命中 `贷款[*].贷款编号` 模式），生成 `${贷款[1].贷款编号}`

#### Scenario: 精确匹配不受剪枝影响
- **WHEN** 值 `8888` 只存在于 `贷款[1].贷款编号`
- **THEN** 本地精确匹配仍能把文本中的 `8888` 映射到 `贷款[1].贷款编号`
