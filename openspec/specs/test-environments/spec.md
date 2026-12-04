# test-environments Specification

## Purpose
让一个项目能够描述被测系统的多个测试环境（SIT / UAT / 灰度等），每个环境持有一组变量（含 baseUrl），供用例与登录方式通过占位符引用；每个用例可独立指定自己的执行环境。

## Requirements

### Requirement: 环境归属项目并可增删改查

平台 SHALL 提供环境的列表、创建、更新、删除接口（`/api/platform/environments`），环境必须属于一个存在的项目；`name` 必填且不超过 50 字符，同一项目内名称唯一；`baseUrl` 不超过 255 字符；`variables` 为键值均为字符串的对象，key 必须匹配 `^[A-Za-z_][A-Za-z0-9_]{0,30}$`，数量不超过 100，值长度不超过 1000。

#### Scenario: 创建环境
- **WHEN** 以 `name="UAT", baseUrl="http://test1.uat.com", variables={"adminUser":"lisi"}` 创建环境
- **THEN** 返回 201 与新环境，列表中可见

#### Scenario: 同项目重名
- **WHEN** 同一项目再次创建名为 `UAT` 的环境
- **THEN** 返回 400

### Requirement: 环境变量可填写描述

平台 SHALL 允许为每个环境变量保存一段用户填写的描述（仅用于展示，不参与占位符解析）。描述随环境创建 / 更新一并提交（`variableDesc`，变量名 → 描述的对象）；描述长度不超过 200 字符；`variableDesc` 必须是对象且 key 合法，否则返回 400。描述只对仍然存在的变量保留：更新时删除某变量，其描述一并清除；更新未携带 `variableDesc` 时保持原值。

#### Scenario: 保存带描述的环境
- **WHEN** 以 `variables={"custName":"张三","token":"t1"}, variableDesc={"custName":"客户姓名"}` 创建环境
- **THEN** 创建成功，再次查询时 `variableDesc` 为 `{"custName":"客户姓名"}`

#### Scenario: 删除变量后描述清除
- **WHEN** 更新环境把 `token` 以外的变量都删掉（提交 `variables` 与新的 `variableDesc`）
- **THEN** 保存后的 `variableDesc` 只含 `token`（若新描述里还有它）

#### Scenario: 描述超长
- **WHEN** 某变量的描述长度为 201
- **THEN** 返回 400，错误信息包含变量名

### Requirement: 环境配置表单分页签且尺寸充足

环境编辑表单 SHALL 分为"基本信息"（名称 / baseUrl / 描述）与"环境变量"（变量名 / 变量值 / 描述）两个页签；保存 / 删除按钮 SHALL 在两个页签下都可见；变量表 SHALL 可滚动且为三列布局；悬浮窗宽度 SHALL 不小于原 860px（窄屏下不超过视口 94%）。

#### Scenario: 切换页签
- **WHEN** 用户在环境配置悬浮窗中选中一个环境
- **THEN** 可在"基本信息"与"环境变量"之间切换，两个页签都能看到"保存"按钮

#### Scenario: 变量有错时定位
- **WHEN** 用户在"基本信息"页签点保存，而变量表里有非法变量名
- **THEN** 自动切到"环境变量"页签并提示错误

#### Scenario: 变量 key 非法
- **WHEN** 创建环境时 `variables` 含 key `a-b`
- **THEN** 返回 400，错误信息包含该 key

### Requirement: 用例记录自己的执行环境

`test_cases` SHALL 有可空的 `environmentId`（用例级字段，仅对该用例生效）。创建与更新用例接口 SHALL 接受可选 `environmentId`：传空（`null` / 空串）表示不使用环境；传值时环境必须存在且属于用例所在项目，否则返回 400。平台 SHALL NOT 提供项目级"当前环境"用于执行解析。

#### Scenario: 给用例设置环境
- **WHEN** 更新用例 C（属于项目 P），`environmentId = E`（E 属于 P）
- **THEN** 保存成功，再次查询用例 C 返回 `environmentId = E`

#### Scenario: 设置其它项目的环境
- **WHEN** 更新项目 P 的用例，`environmentId` 属于项目 Q
- **THEN** 返回 400，用例原环境不变

#### Scenario: 清除用例环境
- **WHEN** 更新用例时 `environmentId` 传空串
- **THEN** 保存成功，用例 `environmentId` 为空，之后执行按"不使用环境"处理

#### Scenario: 其它用例不受影响
- **WHEN** 同一项目下用例 A 设置为环境 E、用例 B 未设置
- **THEN** B 的执行不使用任何环境，A 的设置对 B 无影响

### Requirement: 删除环境时清除用例引用

删除环境时，平台 SHALL 把引用该环境的所有用例的 `environmentId` 置空；已产生的执行记录不受影响。

#### Scenario: 删除正在使用的环境
- **WHEN** 删除被用例 A、C 引用的环境 E
- **THEN** 环境列表中不再有 E，用例 A、C 的 `environmentId` 为空；之后执行 A、C 不报错，按"不使用环境"执行

### Requirement: 执行环境取值：请求指定 > 用例字段 > 无环境

所有执行入口（单条、调试、创建即执行、批量、计划）SHALL 接受可选的 `environmentId`：非空且有效时使用该环境（必须属于用例所在项目，否则返回 400）；未传或为空时使用**用例自己**的 `environmentId`；用例也未设置（或所设环境已不存在）时视为"无环境"，执行照常进行、参数取用例默认值。SHALL NOT 回退到项目级的任何环境设置。

#### Scenario: 前端指定环境
- **WHEN** 请求带 `environmentId = E`（E 属于用例所在项目）
- **THEN** 本次执行使用环境 E 的变量解析参数

#### Scenario: 未指定环境，用例自己设置了
- **WHEN** 请求未带 `environmentId`，用例的 `environmentId = E`
- **THEN** 本次执行使用环境 E

#### Scenario: 未指定环境，用例也未设置
- **WHEN** 请求未带 `environmentId`，用例的 `environmentId` 为空
- **THEN** 执行正常提交，参数仅取用例默认值，`cacheKey = base`

#### Scenario: 环境不属于该项目
- **WHEN** 请求带 `environmentId = X`，X 属于其它项目
- **THEN** 返回 400

### Requirement: 执行记录保存环境与参数快照

平台 SHALL 在执行记录中保存本次使用的环境 ID，以及最终解析出的参数值快照（键值对）；调试执行不落库，不产生记录。报告详情 SHALL 展示环境名称；环境已删除时展示"（已删除）"。

#### Scenario: 查看执行记录
- **WHEN** 在环境 UAT 下执行参数化用例
- **THEN** 该次执行记录的环境为 UAT，参数快照等于本次使用的全部参数值

#### Scenario: 调试执行
- **WHEN** 调试执行一条参数化用例
- **THEN** 引擎按参数渲染并执行，但平台不新增执行记录
