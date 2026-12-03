# Proposal: 用例参数化与多环境执行

## 背景 (Why)

平台目前以自然语言（NLP/YAML）或录制代码（CODE）驱动 UI 自动化，但测试数据是**写死在脚本里**的：客户姓名、订单号、被测系统 URL、登录账号全部以字面量存在于 `test_cases.nlp / yamlFlow / script / url` 与 `login_methods.login_url / username / password` 中。同一个业务流程要在 SIT、UAT、BASE、灰度等多个环境执行时，只能复制用例改数据，维护成本随环境数线性增长，也不符合"业务流程与测试数据分离"的测试工程实践。

本次把测试数据从脚本中抽离为**参数**，把环境差异收敛为**环境变量表**，为后续多环境批量执行、数据驱动打下基础。

## 变更内容 (What Changes)

- **用例级参数**：`test_cases` 新增 `params` JSON 字段，声明参数 `name / defaultValue / desc`（仅 string，名称大小写敏感）；同一用例内名称唯一，校验规则 `^[A-Za-z_][A-Za-z0-9_]{0,30}$`。
- **环境**：新增 `environments` 表，归属项目，保存 `name / baseUrl / variables(JSON)`；`test_cases` 新增 `environment_id`，**每个用例独立设置自己的执行环境、仅对该用例生效**（未设置 = 不使用环境）。
- **占位符语法**：统一使用 `${name}`，`$${name}` 为转义；单遍替换、不递归、不支持函数/表达式；未解析的占位符原样保留并告警，不拦截执行。
- **解析优先级**：`执行时传入 > 环境变量 > 用例默认值`；环境变量为扁平命名空间，用例不必声明即可引用（如 `${baseUrl}`、登录方式里的 `${adminUser}`）。
- **渲染位置**：平台只下发原始用例文本与解析好的 `params` 表，**执行引擎在 `worker.ts` 入口统一渲染** `nlp / yamlScript / script / targetUrl / 登录方式五字段`；平台侧另有一份同样的扫描逻辑用于预览与告警。
- **执行入口**：单条/调试/创建即执行/批量/计划执行均支持 `environmentId` 与 `params`（`Map<String,String>`，为数据驱动留口子）；执行环境按 **请求指定 > 用例字段 > 无环境** 取值，不再有项目级"当前环境"；`execution_record` 记录 `environment_id` 与 `params_snapshot`，报告展示环境名。
- **缓存按环境分片**：含占位符的用例/登录方式，Midscene 缓存 id 追加 `__{cacheKey}`（`cacheKey = env_{环境ID}`，无环境时为 `base`）；新增 `case_caches` 表按 `(case_id, cache_key)` 保存多份缓存；不含占位符的存量用例缓存 id 与存储**完全不变**。
- **录制脚本反向还原**：NLP/YAML 执行成功录制脚本时，把"整体等于某参数值"的字符串参数还原为 `${name}`，使 CODE 模式同样可参数化。
- **前端**：NLP/YAML 编辑框统一换为 CodeMirror 6 的 `PlaceholderEditor`，占位符高亮、悬停可点击，点击展示解析链；创建页与用例详情页新增"执行环境"下拉（随用例保存，仅对该用例生效）与"环境配置"悬浮窗；项目设置页新增环境配置；新增执行确认弹窗（显示该用例的环境名 + 可改参数表）。
- **AI 生成规则**：`YAML_SYSTEM_PROMPT` 要求模型原样保留 `${}` 占位符；NLP 标准化不拆分占位符。

不在范围：数据驱动（多行数据集循环执行，本期仅以 `Map` 传参留口子）；项目级参数；占位符函数/表达式（随机数、时间戳等仍走 `[动态]` 标记）；Chrome 插件的占位符交互（插件端仅后端渲染生效，环境取用例自己的设置）；执行时临时切换环境（用例换环境 = 修改用例字段并保存）；登录缓存的平台侧下发/回传（属 `login-cache-carry` 变更，本变更只做登录缓存 id 分片）；存量数据迁移。

## Capabilities

### New Capabilities

- `case-parameters`：用例级参数的定义、校验、去重与保存。
- `test-environments`：项目下环境的增删改查、用例级执行环境字段（`test_cases.environment_id`）与执行时的取值优先级、环境变量表。
- `placeholder-resolution`：占位符语法、解析优先级、引擎侧渲染、占位符来源分析接口、执行记录快照。
- `parameterized-cache`：含占位符的用例/登录方式的 Midscene 缓存按环境分片存储与回传。
- `recorded-script-placeholder-restore`：录制脚本把参数值还原为占位符。
- `placeholder-editor`：前端编辑器中占位符的高亮、悬停与点击查看解析链；用例级环境下拉与悬浮配置窗；执行确认弹窗。

### Modified Capabilities

无（`openspec/specs/` 当前为空，既有能力规格散落在各变更目录下，本次不改动）。

## 影响

- **数据库**：2 个迁移文件——新增 `environments`、`case_caches` 两张表；`test_cases.params`、`test_cases.environment_id`、`execution_record.environment_id / params_snapshot` 列；`projects.last_environment_id`（早期方案遗留，可空，前端已不使用）。
- **后端**：`TestCase` / `Project` / `ExecutionRecord` 实体；新增 `Environment` 实体与 Mapper、`EnvironmentService` / `EnvironmentController`、`ParameterService`、`PlaceholderScanner`；`ExecuteRequest`（`params` / `cacheKey`）；`ExecuteCaseRequest` / `DebugExecuteRequest` / `CreateAndExecuteRequest` / `BatchExecuteRequest` 与计划执行接口新增 `environmentId` / `params`；`CaseExecutionService`（解析、cacheKey、快照、缓存读写分流）、`BatchExecutionService`、`PlanExecutionService`、`DebugExecutionService`、`CreateAndExecuteService`、`TestCaseService`（参数校验、缓存列表）、`InternalCacheController`（`cacheKey`）、`YamlGeneratorService` / `NlpStandardizationService`（占位符保留规则）；`ProjectController` 的设置项目当前环境接口保留（前端不再调用）。
- **执行引擎**：请求字段四层同步（`params` / `cacheKey`）；新增 `core/placeholder.ts`；`core/worker.ts`（入口渲染、缓存 id 分片、上传带 cacheKey、录制入参）；`core/yaml-runner.ts`、`core/code-runner.ts`（缓存 id 来源）；`recorder/code-recorder.ts`（按分片缓存读取、反向还原）。
- **前端**：新增 `PlaceholderEditor.vue`、`PlaceholderInput.vue`、`ParamPanel.vue`、`EnvironmentSelect.vue`、`EnvironmentConfigDialog.vue`、`EnvironmentEditor.vue`、`ExecuteConfirmDialog.vue`；改动 `views/create`、`views/detail`、`views/cases`、`views/plans`、`views/project-settings`、`components/common/AiScriptGeneratorDialog.vue`、`components/code/CodeViewer.vue`、`components/yaml/YamlEditor.vue`、`api/*`、`stores/*`、`types/index.ts`；`package.json` 显式声明 `@codemirror/view` / `@codemirror/state`（当前靠 `codemirror` 元包传递依赖）。
- **接口**：新增环境 CRUD、设置当前环境、占位符解析 3 组端点；执行类接口新增可选字段，向后兼容；`PUT /internal/caches/{caseId}` 新增可选 `cacheKey` 查询参数。
- **验证分工**：代码编写、各层编译、单元测试由开发代理完成；端到端验收（真实浏览器执行、多环境切换、缓存命中、录制还原）由项目负责人自行完成，`verification/` 提供用例清单与记录模板。
