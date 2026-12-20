# Spec: case-execution-config

## ADDED Requirements

### Requirement: 单条用例执行配置持久化

系统 SHALL 在 `test_cases` 表提供 `execution_config` 字段（JSON 字符串）保存单条用例的执行参数，包含 `dispatchMode`、`loginMethodId`、`executionMode`、`headless`、`deepLocate`、`replanningCycleLimit`、`params`。

#### Scenario: 用户保存执行配置
- **WHEN** 用户在用例详情页打开「执行配置」并点击「保存配置」
- **THEN** 配置以 JSON 写入该用例的 `execution_config` 字段，刷新详情页后回填上次保存值

#### Scenario: 存量用例无执行配置
- **WHEN** 用例 `execution_config` 为空或 JSON 非法
- **THEN** 前端与后端使用默认配置：不登录、自然语言执行、有头、开启深度定位；不在用户保存前写入数据库

### Requirement: 执行方式默认规则

系统 SHALL 按用户是否配置个人执行机地址决定默认执行方式：配置了执行机地址 → 本地执行；未配置 → 平台节点执行。已保存的用例配置中 `dispatchMode` 优先于默认规则。

#### Scenario: 无配置且用户配置了执行机地址
- **WHEN** 用例无执行配置，当前用户 `execute_service_url` 非空
- **THEN** 默认执行方式为本地执行机（`LOCAL`）

#### Scenario: 无配置且用户未配置执行机地址
- **WHEN** 用例无执行配置，当前用户 `execute_service_url` 为空
- **THEN** 默认执行方式为平台节点（`PLATFORM`）

#### Scenario: 已保存配置显式指定执行方式
- **WHEN** 用例执行配置 `dispatchMode=LOCAL`（或 `PLATFORM`）
- **THEN** 用例级执行派发按该执行方式路由，不受项目执行方式与用户个人地址影响

### Requirement: 详情页执行不再每次弹框

用例详情页点击「执行」SHALL 直接按生效执行配置发起执行，不再弹出执行配置/确认框；配置仅通过「执行配置」弹窗修改并保存。

#### Scenario: 点击执行使用已保存配置
- **WHEN** 用户已保存执行配置后点击「执行」
- **THEN** 执行请求携带配置的登录账户、执行模式、有头/无头、深度定位、重规划次数、参数覆盖与执行方式直接提交
