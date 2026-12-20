# Proposal: case-execution-config

## 为什么改

用例详情页点击「执行」时每次都弹出执行确认框，要求用户重复选择登录账户、执行模式、有头/无头、定位精度等参数，操作繁琐且无法沉淀单条用例的执行偏好。同时「平台节点 / 本地执行机」执行方式目前只在项目设置层级配置，需要下放到单条用例。

## 改什么

1. `test_cases` 新增 `execution_config` 字段，以 JSON 记录单条用例的执行配置：
   `dispatchMode`（平台节点 / 本地执行机）、`loginMethodId`、`executionMode`（NLP / YAML / CODE）、`headless`、`deepLocate`、`replanningCycleLimit`、`params`。
2. 用例详情页新增「执行配置」入口：打开与执行确认框一致的配置弹窗（新增执行方式选择），点击「保存配置」后写入 `execution_config`；点击「执行」不再弹框，直接按已保存配置执行。
3. 存量用例无 `execution_config` 时使用默认值：不登录、自然语言执行、有头、开启深度定位；执行方式默认规则：用户配置了个人执行机地址 → 本地执行，否则 → 平台节点执行。配置仅在用户保存后入库。
4. 后端执行派发对用例级执行优先读取配置中的 `dispatchMode`，未配置时按用户个人执行机地址默认规则路由；执行参数（模式 / 登录 / 有头 / 深度定位 / 重规划次数 / 参数覆盖）在未显式传参时回退到用例保存的执行配置。
5. 新增 Flyway 迁移脚本 `V20261217__add_case_execution_config.sql`。

## 影响范围

- 后端：`TestCase`、`TestCaseController`、`ExecuteCaseRequest`、`ExecuteController`、`CaseExecutionService`、`ExecutionDispatcher`、新增 `CaseExecutionConfig`。
- 数据库：`test_cases.execution_config`（LONGTEXT NULL）。
- 前端：`types`、`api/cases.ts`、`utils/caseExecutionConfig.ts`（新增）、`ExecuteConfirmDialog.vue`、`CaseMetaBar.vue`、`views/detail/index.vue`。
- 项目设置中的执行方式保留用于无单条用例上下文的入口（调试、创建并执行等）；单条用例执行按用例级执行配置 / 默认规则判定。
