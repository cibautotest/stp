# 任务清单：case-parameterization-environments

> 进度追踪唯一事实源：实施过程中实时勾选 [x]
> 分工约定：开发代理负责代码编写、各层编译、单元测试；端到端验收（真实浏览器执行、多环境切换、缓存命中、录制还原）由项目负责人执行，用例清单见 `verification/test-cases.md`。
> 编译命令：后端 `cd backend; $env:JAVA_HOME="D:\jdk-11"; mvn -q -pl platform-service -am compile -DskipTests`；引擎 `cd execute-service; npx tsc`；前端改动文件 `read_lints` 零错误。

## 1. 数据库与实体

- [x] 1.1 新增迁移 `V20261129__add_case_params_and_environments.sql`：建 `environments`、`case_caches`，`test_cases` 加 `params`，`projects` 加 `last_environment_id`，`execution_record` 加 `environment_id` / `params_snapshot`；用 node 去掉 BOM 的临时文件 source 到本地 `uitest` 库，`SHOW CREATE TABLE` 确认结构，并确认文件无 BOM
- [x] 1.2 `TestCase.params`、`Project.lastEnvironmentId`、`ExecutionRecord.environmentId / paramsSnapshot` 字段加入实体；新增 `Environment`、`CaseCache` 实体与对应 Mapper（`BaseMapper`）；`mvn compile` 退出码 0

## 2. 后端：占位符与参数解析核心

- [x] 2.1 新增 `util/PlaceholderScanner`：`scan(text)`、`containsPlaceholder(text)`、`names(text)`；先写 JUnit `PlaceholderScannerTest`（red）：基本占位、`$${}` 转义不计入、`${a b}`/`${1x}` 不识别、`$${a}` 后紧跟 `${b}` 的多命中；实现到通过（green）
- [x] 2.2 新增 `model/CaseParam`（`name / defaultValue / desc`）与 `TestCaseService` 中的参数校验：名称正则、大小写敏感去重、长度限制；JUnit 覆盖合法保存、非法名 400、重名 400、`Name` 与 `name` 视为不同；用例创建/更新请求与响应带上 `params`
- [x] 2.3 新增 `service/ParameterService.resolve(projectId, environmentId, params, overrides, texts)`：优先级 `overrides(非 null 非空) > env.variables > default`，`variables.baseUrl` 优先于 `baseUrl`，返回 `values / sources / unresolved`；JUnit 覆盖 design D3 全部样例（6 个场景），red→green
- [x] 2.4 新增 `POST /api/platform/params/resolve`（`ParameterController`）：校验 `projectId` 存在（404）、`environmentId` 属于该项目（400）、为空则不使用环境（**不再回退项目当前环境**，见第 14 组）；JUnit（Mock Mapper）覆盖 200 / 400 / 404

## 3. 后端：环境管理

- [x] 3.1 新增 `EnvironmentService`：CRUD（按项目、`deleted` 过滤）、同项目名称唯一、`variables` key 正则与数量/长度限制；删除时清空引用它的用例 `test_cases.environment_id`（及遗留的 `projects.last_environment_id`）；JUnit 覆盖创建、重名 400、key 非法 400、删除环境后用例引用置空
- [x] 3.2 新增 `EnvironmentController`（`/api/platform/environments`：`GET?projectId`、`POST`、`PUT /{id}`、`DELETE /{id}`）与 `ProjectController` 新增 `PUT /{projectId}/last-environment`；`projects` 查询响应包含 `lastEnvironmentId`；JUnit 覆盖设置成功、设置其它项目环境 400、清除成功；`mvn compile` 退出码 0

## 4. 后端：执行链路接入

- [x] 4.1 `ExecuteRequest` 新增 `params: Map<String,String>`、`cacheKey: String`；`ExecuteCaseRequest` / `DebugExecuteRequest` / `CreateAndExecuteRequest` / `BatchExecuteRequest` 新增 `environmentId`、`params`；`POST /plans/{id}/execute` 接受可选 body `{environmentId}`；Controller 薄层透传
- [x] 4.2 `CaseExecutionService` 新增带 `ExecutionOptions{environmentId, paramOverrides}` 的 `execute` 重载（现有重载委托，options 为空）；`buildExecuteRequest` 中：解析环境（**请求 ID → 用例字段 → 无**，见第 14 组）、校验请求指定的环境属于用例项目、调用 `ParameterService.resolve` 得到参数表、写入 `request.params`；请求指定的环境不属于该用例项目时抛 400；JUnit 覆盖三种环境来源与 400
- [x] 4.3 `buildExecuteRequest` 计算 `cacheKey`：按 design D4 判定（用例四字段 + 启用统一登录的登录方式五字段）→ `env_{id}` / `base` / `null`；`cacheKey` 非空时从 `case_caches` 读 `cacheContent`，为空时沿用 `test_cases.cache_content`；JUnit 覆盖"不含占位符 → null"、"登录方式含占位符 → 分片"、"仅转义 → null"、"分片缓存存在时下发内容"
- [x] 4.4 `createExecutionRecord` 写入 `environmentId` 与 `paramsSnapshot`（最终解析值 JSON）；`BatchExecutionService`、`PlanExecutionService`、`CreateAndExecuteService`、`DebugExecutionService` 透传 `environmentId / params`（调试不落库）；JUnit 覆盖快照等于解析值、调试不写记录
- [x] 4.5 `InternalCacheController.upload` 新增可选查询参数 `cacheKey`：空 → 原逻辑；非空 → upsert `case_caches`（`TestCaseService` 新增 `upsertShardedCache / getShardedCache / listShardedCaches / deleteShardedCaches`）；新增 `GET /cases/{id}/caches` 返回 `{ cacheContent, shards: [{cacheKey, content}] }`（需登录；原 text/plain 缓存端点保留）；JUnit 覆盖 200 / 401 / 404 / 413 / 非法 key 400 与分片 upsert；用例删除（单删 / 批量删）时同步删除 `case_caches` 行
- [x] 4.6 报告列表/详情接口返回 `environmentName`（联查 `environments`，已删除返回 null，前端显示"（已删除）"）；`mvn -q -pl platform-service -am test` 全部通过，输出记入 `verification/evidence.md`

## 5. 后端：AI 生成与标准化保留占位符

- [x] 5.1 `YamlGeneratorService.YAML_SYSTEM_PROMPT` 新增规则"`${name}` 占位符原样保留、不视为 `[动态]`"（流式/非流式共用，确认仍为单一常量）；`NlpStandardizationService` AI 提示词追加同样约束，本地正则降级路径保证不拆分 `${name}`；JUnit 覆盖本地降级路径下 `打开 ${baseUrl} 然后输入 ${custName}` 的输出两行各保留完整占位符

## 6. 执行引擎：占位符渲染与请求字段同步

- [x] 6.1 新增 `core/placeholder.ts`：`scan`、`contains`、`render(text, params)`、`renderAll(input)`；先写 Vitest `tests/placeholder.test.ts`（red），用例与 2.1/2.3 的 Java 样例**逐条对应**（转义、非法名、单遍不递归、未解析保留、值含 `${}`）；实现到通过
- [x] 6.2 请求字段四层同步：`models/test-case.ts` 加 `params?: Record<string,string>`、`cacheKey?: string` → `api/schemas.ts` → `api/openapi-schemas.ts` → `queue/interface.ts` → `core/orchestrator.ts` 两处 enqueue → `core/worker.ts` 解构；`npx tsc` 退出码 0
- [x] 6.3 `worker.ts` 入口调用 `renderAll`：渲染 `nlp / yamlScript / script / targetUrl / loginMethod 五字段`，渲染结果传给 runner 与 code-runner，**原始文本**保留给录制器；存在 `unresolved` 时 `logger.warn` 列出名称；Vitest 覆盖"未下发 params 时渲染结果与原文一致"与"登录方式 username 被渲染"

## 7. 执行引擎：缓存分片与回传

- [x] 7.1 `worker.ts` 计算 `cacheId = cacheKey ? \`${caseId}__${cacheKey}\` : caseId` 并作为参数传给 `yaml-runner.run / runNlp`（替换内部 `cache: { id: caseId }` 两处）、`code-runner.run`、`runLoginStage`（`login_${id}__${cacheKey}`）；`npx tsc` 退出码 0
- [x] 7.2 `uploadCacheIfPresent` 改为读 `cacheId` 对应文件，`PUT /internal/caches/{caseId}` 带 `?cacheKey=`（为空不带）；Vitest 覆盖 URL 拼接两种情况与"失败只告警不抛出"；`npx vitest run` 全部通过

## 8. 执行引擎：录制反向还原

- [x] 8.1 `CodeRecorder.generateScript` 入参扩展 `rawNlp / rawYamlScript / cacheId / params`；`loadCacheSources` 读 `cacheId` 文件；先写 Vitest `tests/code-recorder-restore.test.ts`（red）：单参数还原、不做子串替换、候选按步骤限定、空值不还原、未还原时 warn、不含占位符时输出与现状逐字节一致
- [x] 8.2 实现按步骤候选集的整参数还原与单引号输出（`emit` 字符串统一单引号转义，禁止落进反引号）；`worker.ts` 调用处传入原始文本与参数；`npx vitest run` 全部通过，输出记入 `verification/evidence.md`；`npm run build` 退出码 0

## 9. 前端：基础设施

- [x] 9.1 `package.json` 显式加入 `@codemirror/view`、`@codemirror/state`（与 `codemirror` 元包同主版本），`npm install` 成功；`types/index.ts` 新增 `CaseParam`、`Environment`、`PlaceholderResolution` 类型，`TestCase.params`、`Project.lastEnvironmentId`、`Report.environmentName`
- [x] 9.2 `api/cases.ts` 新增 `resolvePlaceholders`；`api/project.ts`（或新文件 `api/environments.ts` 并在 `api/index.ts` 桶导出）新增 `getEnvironments / createEnvironment / updateEnvironment / deleteEnvironment`（`setLastEnvironment` 已随第 14 组移除）；`executeCase / debugExecute / createAndExecute / batchExecuteCases` 与 `api/plans.ts` 的 `executePlan` 透传 `environmentId / params`；`stores/cases.ts`（`runCase / runCaseAsync`）、`stores/plans.ts`（`runPlan`）、`stores/project.ts`（环境列表）同步；`read_lints` 零错误
- [x] 9.3 新增 `utils/placeholder.ts`（纯函数：切分 token、按解析结果给 token 着色分类 `declared / env / unresolved`、执行参数表"留空 = 不覆盖"的过滤）；先写 Vitest（red）覆盖转义、分类、空值过滤，再实现到通过

## 10. 前端：编辑器组件

- [x] 10.1 新增 `components/common/PlaceholderPopover.vue`：接收解析结果与占位符名，渲染"执行时传入 → 环境变量 → 用例默认值 → 结果 / 无来源标黄"卡片；`read_lints` 零错误
- [x] 10.2 新增 `components/code/PlaceholderEditor.vue`（CodeMirror 6：`ViewPlugin` mark decoration 高亮 + `cursor: pointer`、`hoverTooltip` 摘要、点击弹 `PlaceholderPopover`；props `modelValue / language / readonly / disabled / placeholder / minRows / resolution`；输入即 emit、外部值变化增量刷新文档）；`AiScriptGeneratorDialog.vue` 两个 textarea 与创建页 `nlpInstruction`、详情页 `nlpText` 替换为该组件，YAML 只读 `<pre>` 改为只读 `PlaceholderEditor`；`read_lints` 零错误，`npm run build` 通过
- [x] 10.3 `CodeViewer.vue` 新增可选 props `language`（默认 `typescript`）与 `placeholderResolution`，非空时挂同一高亮/悬停/点击插件；详情页 `ScriptPanel.vue` CODE Tab 传入解析结果；`read_lints` 零错误
- [x] 10.4 新增 `components/common/PlaceholderInput.vue`（`el-input` + 状态点 + 点击弹 `PlaceholderPopover` 列表）；替换 `YamlEditor.vue` 的 `instruction / value / url`、创建页登录内联表单与详情页登录弹窗的 `loginUrl / username / password / stepsNlp`、用例测试地址输入框；解析请求 300ms 防抖；`read_lints` 零错误
- [x] 10.5 新增 `components/common/ParamPanel.vue`（增删参数、名称/默认值/描述编辑、重名即时提示、占位符三态列表）；接入创建页与详情页；保存时随用例提交 `params`；`read_lints` 零错误

## 11. 前端：环境选择与配置

- [x] 11.1 新增 `components/env/EnvironmentEditor.vue`（列表 + 编辑表单 name / baseUrl / 变量键值表 + 保存/删除）；新增加载与保存逻辑调用 9.2 的 api；`read_lints` 零错误
- [x] 11.2 项目设置页 `views/project-settings/index.vue` 改为 `el-tabs`（"执行设置"承载现有表单；"测试环境"挂 `EnvironmentEditor`）；`read_lints` 零错误
- [x] 11.3 新增 `components/env/EnvironmentConfigDialog.vue`（`el-dialog` 包裹 `EnvironmentEditor`，保存后 emit `changed`）与 `components/env/EnvironmentSelect.vue`（`el-select` 可清除 + 末尾"环境配置"项 + `changed` 事件转发 + 无环境时"未配置环境"）；首版为"`@change` 自动保存为项目当前环境"，已按第 14 组改为**只回传 v-model、不自动保存**；`read_lints` 零错误
- [x] 11.4 首版在 `views/cases/index.vue` 与 `views/plans/index.vue` 工具栏接入 `EnvironmentSelect`；已按第 14 组**移除**两处下拉

## 12. 前端：执行确认弹窗与执行链路

- [x] 12.1 新增 `components/common/ExecuteConfirmDialog.vue`：显示环境名、未解析占位符提示、参数表（留空 = 不覆盖）；确认时只以 `params` 调 `caseStore.runCase`（环境由后端按用例字段解析，见第 14 组）；`read_lints` 零错误
- [x] 12.2 详情页 `handleExecute` 与用例列表"执行"按钮改为先弹 `ExecuteConfirmDialog`；批量执行与计划执行不携带环境（各用例按自己的环境执行）；创建页调试执行携带表单里选的 `environmentId / params`；`read_lints` 零错误
- [x] 12.3 报告详情展示"环境：{environmentName}"，环境为空显示"（已删除）"；用例缓存弹窗按分片分组展示；`read_lints` 零错误，`npm run build` 退出码 0

## 13. 编译、单测汇总与验证资产

- [x] 13.1 后端 `mvn -q -pl platform-service -am compile -DskipTests` 与 `mvn -q -pl platform-service -am test` 退出码 0；引擎 `npx tsc`、`npx vitest run`、`npm run build` 退出码 0；前端改动文件 `read_lints` 零错误、`npx vitest run` 通过；各命令退出码与用例数记入 `verification/evidence.md`
- [x] 13.2 `verification/test-cases.md` 为每条用例标注"执行方"（开发代理：单测可覆盖项；项目负责人：端到端项），并链接单测代码位置
- [x] 13.3 交付说明列出部署清单（SQL 迁移、platform-service jar、execute-service dist、前端 dist）与"未验证项"（端到端由项目负责人执行）；端到端结论由负责人回填 `verification/report.md`

## 实施备注（与任务描述的出入 / 补充说明）

- **JDK 路径**：本机无 `D:\jdk-11`，实际使用 `C:\Program Files\Java\jdk-11.0.32`。
- **10.2 / 10.3**：详情页 YAML 只读区在 `components/detail/ScriptPanel.vue` 内改为只读 `PlaceholderEditor`；`CodeViewer` 新增 `language`（默认 `typescript`，支持 `yaml` / `text`）与 `placeholderResolution`（传入即启用占位符扩展），点击弹出的解析链卡片挂在 `CodeViewer` 根节点内。
- **10.4**：`PlaceholderInput` 额外透传 `size`，以兼容详情页登录弹窗的 `size="small"`。
- **10.5**：详情页参数面板默认折叠（有已声明参数时自动展开），保存时仅在参数有改动才提交 `params`；参数定义非法时保存被阻断。新增纯函数 `utils/placeholder.ts#normalizeCaseParams`（含单测）。
- **11.4 / 12.1 / 12.2（已被第 14 组取代）**：首版按"项目共享当前环境"实现（列表页/计划页下拉、计划执行带项目当前环境 ID、确认框取用例所属项目的当前环境）。用户要求改为用例级后已重做，现行为：
  - 执行确认弹窗的环境取**用例自己的** `environmentId`，确认后请求不带环境 ID（后端按用例字段解析，环境已删除时按"无环境"执行而不是 400）；
  - 创建页"调试"携带表单里选的环境 ID 与已声明参数的默认值；"创建并执行"入口当前页面未暴露按钮，数据层携带表单的环境 ID；批量执行当前页面无入口，计划执行不再带环境。
- **12.3**：报告列表新增"环境"列、详情抽屉顶部展示"环境：xxx"（未用环境不显示，已删除显示"（已删除）"）；缓存弹窗按"基础缓存 / 分片缓存·环境名"分组，分片的环境名由详情页按项目环境列表映射。
- **12.3 未做**：用例管理页的"查看缓存"弹窗仍为单一文本（未接分片），分片展示在详情页。
- **13.x**：API 实测与端到端均未执行（按分工由项目负责人完成），已在 `verification/report.md` 列为未验证项。
- **并行编辑丢改动（已修复）**：排查发现同一文件并行多处编辑时会互相覆盖，导致首版创建页"保存用例"的参数校验与 `params` 提交丢失（用例参数保存不生效），以及本轮详情页"执行环境"行丢失；两处均已补回，并对全部改动文件的关键标记逐项核对（其余完整）；之后对同一文件一律顺序编辑。

## 14. 调整（2026-11-30）：执行环境改为用例级字段

> 用户反馈：单条用例要**独立设置测试环境、单独生效**，不在用例列表上配置、不对其余用例生效。已确认：环境存为用例字段；未设置的用例不使用环境；用例列表页与测试计划页的环境下拉都去掉。

- [x] 14.1 新增迁移 `V20261130__add_case_environment_id.sql`（`test_cases.environment_id VARCHAR(64) NULL`，文件无 BOM）；`TestCase` 实体加 `environmentId`（`@Size(max=64)`）
- [x] 14.2 `EnvironmentService`：`resolveEffective` 不再回退项目当前环境；新增 `resolveForCase(projectId, requestedId, caseEnvironmentId)`（请求指定 > 用例字段 > 无环境；用例字段指向已删除的环境按无环境）与 `normalizeCaseEnvironment`（保存用例时校验）；删除环境时清空用例引用。先改 JUnit（`EnvironmentServiceTest`：不回退 / `resolveForCase` 四种分支 / 请求环境非法 400 / 保存校验 / 删除清用例引用）再实现
- [x] 14.3 `CaseExecutionService.applyParameters` 改用 `resolveForCase`；`TestCaseController` 创建/更新用例时校验并保存 `environmentId`（传空串 = 清除）；`CreateAndExecuteService` 把请求的 `environmentId` 写入新用例。`CaseExecutionParameterTest` 改为覆盖"用例设了环境 / 未设 / 请求指定优先 / 请求环境非法 400"；`mvn -q -pl platform-service -am test` 19 类 121 例全部通过
- [x] 14.4 前端：`TestCase.environmentId` 类型；`EnvironmentSelect` 改为只回传 v-model、可清除、不自动保存；`stores/project.ts` 删除 `selectEnvironment / lastEnvironmentOf / currentEnvironment*`，`api/environments.ts` 删除 `setProjectLastEnvironment`
- [x] 14.5 创建页与用例详情页新增"执行环境"下拉（随用例保存；详情页保存仅在改动时提交）；占位符预览按用例（草稿）环境解析
- [x] 14.6 移除用例列表页、测试计划页的环境下拉；计划执行不带环境；`ExecuteConfirmDialog` 新增 `environmentId` prop（取用例自己的环境），确认后只带 `params`；项目设置页环境变更回调简化为刷新列表版本号
- [x] 14.7 前端 `read_lints` 零错误、`vue-tsc` 新增错误 0、`npm run build` 退出码 0；`design.md`（D1 / D4 / D6 / D7 / D9 / 风险 / 迁移）、`proposal.md`、四份 `specs/*`、`verification/*` 已同步为用例级方案
- [ ] 14.8 **本地 `uitest` 库应用迁移 `V20261130`**：开发代理未持有数据库密码（配置文件默认值连不上），需项目负责人执行；**未执行前不要重启新版 platform-service**（实体多了 `environment_id` 列，查询会报列不存在）

## 15. 缺陷修复（2026-11-30）：占位符点击卡片关不掉

> 现象：点击 `${name}` 后弹出的解析链卡片一直显示在页面最上方，点别处不消失。原因：原"点外面关闭"把编辑器内部也当成"里面"，在编辑器区域点别处不会关；且卡片挂在编辑器容器内，遇到容器裁切 / 对话框 / 页签切换会残留。

- [x] 15.1 新增 `composables/useAnchoredPopover.ts`：共享的点击弹层逻辑——卡片 `Teleport` 到 `body`；按下卡片以外任意位置 / 任意区域滚动 / 窗口缩放 / `Esc` 关闭；定位纯函数 `placeNearAnchor`（下方优先、放不下翻上方、左右夹在视口内）。先写 Vitest `useAnchoredPopover.test.ts`（7 例，red→green）
- [x] 15.2 `PlaceholderEditor.vue`、`CodeViewer.vue`、`PlaceholderInput.vue` 改用共享弹层（输入框状态点不再用 `el-popover` 手动控制显示）；容器尺寸变化（含被 `v-show` 隐藏、对话框关闭、页签切换）、文档变化、编辑器重建时收起
- [x] 15.3 `read_lints` 零错误、`vue-tsc` 新增错误 0、Vitest 33 例通过、`npm run build` 退出码 0；规格 `placeholder-editor` 新增"占位符点击卡片可随时关闭"

## 16. 新功能（2026-11-30）：占位符联想补全

> 用户需求：根据用例当前选择的环境，前端提前加载环境变量；在 `${}` 内输入变量名时自动联想、给出候选并补全。设计见 `design.md` D12。

- [x] 16.1 `utils/placeholder.ts` 新增纯函数 `placeholderQueryAt`（光标是否处于未闭合的 `${` 内）/ `filterSuggestions`（前缀优先、包含次之、去重、上限）/ `completePlaceholder`（只替换名称片段并补右括号）/ `buildSuggestions`（环境变量 + 用例参数，同名保留环境变量）；先写 Vitest 9 例（red：模块未实现退出码 1）再实现到通过
- [x] 16.2 `composables/usePlaceholderSuggestions.ts`：按项目提前加载环境列表并缓存，环境增删改后失效重载；按用例环境 + 声明参数算出候选
- [x] 16.3 编辑器：`placeholder-extension.ts` 新增 `placeholderCompletion` 与 `placeholderAcceptKeymap`（`Tab` 接受候选）；`PlaceholderEditor.vue` / `CodeViewer.vue` 新增 `suggestions` prop，传入即启用；`package.json` 显式加入 `@codemirror/autocomplete`。按用户要求，补全源挂到语言数据上与语言自带补全**共存**（首版用 `override` 会顶掉录制脚本的 TypeScript 补全，已改）
- [x] 16.4 输入框：`PlaceholderInput.vue` 在有候选且非密码 / 只读 / 禁用时改用 `el-autocomplete`，候选项以"选中后的完整内容"回填并恢复光标
- [x] 16.5 页面下发：创建页、详情页调用 `usePlaceholderSuggestions`，候选透传到 NLP 编辑器、`ScriptPanel`（录制脚本）、`AiScriptGeneratorDialog`、`YamlEditor`（3 个输入框）以及登录方式 / 测试地址输入框
- [x] 16.6 `read_lints` 零错误、`vue-tsc` 新增错误 0、Vitest 42 例通过、`npm run build` 退出码 0；`design.md` D12、规格 `placeholder-editor`"占位符联想补全"、`verification/*` 已同步
- [ ] 16.7 浏览器实测（候选弹出、过滤、`Tab` / `Enter` 补全、输入框回填与光标）——由项目负责人在页面上确认（E20），开发代理未做

## 17. 缺陷修复（2026-11-30）：测试地址填 `${baseUrl}` 无法执行

> 现象：测试地址填 `${baseUrl}` 后点执行，前端提示"测试地址需以 http:// 或 https:// 开头"。原因：详情页 `requireUrl` 写死了字面量前缀校验，没有考虑地址以占位符开头（协议与域名在执行时由环境变量补出）。

- [x] 17.1 `utils/placeholder.ts` 新增纯函数 `isTestUrlAcceptable`（`http(s)://` 开头 **或** 占位符开头；转义 `$${`、占位符不在开头、非法名不通过）；先写 Vitest 3 例（red：函数未实现退出码 1）再实现到通过
- [x] 17.2 详情页 `requireUrl` 改用该函数，提示文案补充"或以占位符开头"；确认后端 `TestCase.url` 只有长度限制、执行引擎在入口渲染 `targetUrl`，无需改动
- [x] 17.3 `read_lints` 零错误、`vue-tsc` 新增错误 0、Vitest 45 例通过、`npm run build` 退出码 0

## 18. 调整 + 新功能（2026-11-30）：录制脚本保留参数化、确认框独立按钮、替换预览

> 用户反馈：① 录制的 Playwright 脚本把值写死（NLP 写 `${paramKey}`、值 `test111`，脚本里直接是 `test111`），希望录制代码保留参数化、执行时按实际值解引用；② 执行前不要再多一步确认，确认框单独弄一个按钮由用户自己触发；③ 直接展示参数替换后的内容并高亮被替换的值，悬浮显示由哪个参数替换而来。设计见 `design.md` D5（第 3/6/7 条调整）、D7（触发方式调整）、D13。

- [x] 18.1 **根因**：录制器只对 `value` / `file` 做"整值相等"还原，`semantic` / `comment`（`@ai` 步骤的语义、AI 兜底提示）与 `goto` 地址不还原；参数值与固定文本拼接（如 `test111自动化用例`）也不命中整值匹配 → 脚本里仍出现本次值
- [x] 18.2 `code-recorder.ts` 新增纯函数 `alignSpans`（原文 ↔ 渲染文逐 token 对齐，得出占位符区间）与 `restoreParamText`（整值相等 → `${name}`；否则字段在渲染文中出现且完整覆盖占位符区间时做子串还原；部分覆盖 / 找不到出处 → 不还原）；步骤的 `value` / `file` / `semantic` / `comment` 均还原（`locate` 保持渲染值以查缓存）；`rawTargetUrl` 还原 `stp.goto` 地址；告警条件改为"带输入值但未还原 / 无输入值且完全未还原"。先写 Vitest（red：5 例失败）再实现到通过
- [x] 18.3 `worker.ts` 向录制器透传 `rawTargetUrl`；CODE 模式解引用沿用入口渲染（`rendered.script`），补 Worker 单测证明录制脚本中的 `${name}` 按本次参数值替换后才交给 `CodeRunner`
- [x] 18.4 前端执行入口：详情页"执行"与用例列表"执行"直接执行（不带确认、不带覆盖参数）；`CaseMetaBar` 与列表操作列新增"确认执行"按钮触发 `ExecuteConfirmDialog`；详情页校验抽为 `validateBeforeExecute`，确认框解析文本改为界面当前内容
- [x] 18.5 `utils/placeholder.ts` 新增纯函数 `resolvePreview`（原文 / 已替换 / 未解析 三类分段）与 `resolvePreviewText`；先写 Vitest 5 例（red）再实现到通过
- [x] 18.6 新建 `components/common/ResolvedPreview.vue`：高亮被参数值替换的内容、`el-tooltip` 悬浮显示"由参数 `${name}` 替换 · 来源 · 值"、未解析占位符黄色虚线框、头部显示环境名与图例；无占位符时不渲染
- [x] 18.9 **（2026-12-01 按用户要求调整）** 预览改为按钮 + 浮窗：详情页顶部"执行"旁（`CaseMetaBar` `@preview`）与创建页"有头调试"旁各加"替换预览"按钮，点击弹出 `el-dialog`（测试地址 / 测试描述 / YAML / 录制脚本分块，全部无占位符时显示空状态）；移除编辑器下方常驻预览。`read_lints` 0 错误、`vue-tsc` 58 条（与基线一致）、Vitest 50 例、`npm run build` 退出码 0
- [x] 18.10 **缺陷修复（2026-12-01）**：保存用例时 `params` 含全空行 `{"name":"","defaultValue":"","desc":""}` 被后端拒绝"参数名不合法"。后端 `CaseParams.parse / validate` 忽略名称、默认值、说明都为空的行（名称为空但填了值仍报错），单测 `CaseParamValidationTest` 8 例通过；前端 `validateCaseParams / stringifyCaseParams` 同步忽略全空行（新增 Vitest 2 例，共 52 例）；`npm run build` 退出码 0。**运行中的 platform-service 需重启后生效**

## 19. 调整（2026-12-01）：环境配置页加大、分页签、变量描述

> 用户反馈：环境设置页面太小，变量多时很局促；要求弄大并分成"基本信息 / 环境变量"两个页签；环境变量除变量名、变量值外增加用户自己填写的描述。设计见 `design.md` D14。

- [x] 19.1 后端：`environments` 加列 `variable_desc`（JSON 对象：变量名 → 描述，VARCHAR(20000)），迁移 `V20261201__add_environment_variable_desc.sql`（无 BOM，**本地库未执行**）；实体 `Environment.variableDesc`；`EnvironmentService.normalizeVariableDesc`（对象 / key 合法 / 描述 ≤ 200）与 `pruneVariableDesc`（只保留仍存在的变量的描述）；创建 / 更新时写入，更新时未传保持原值。先写单测（编译失败 red）再实现：`EnvironmentServiceTest` 15 例、`EnvironmentApiTest` 12 例通过；`variables` 格式与解析逻辑不变
- [x] 19.2 前端纯函数 `utils/placeholder.ts#variableRowsOf`（环境 → 变量行，按变量名对齐描述）/ `buildVariablePayload`（变量行 → `variables` + `variableDesc`，校验变量名、重名、描述长度、空名有值）；Vitest 3 例（共 55 例）
- [x] 19.3 `EnvironmentEditor.vue` 重写为两个页签：**基本信息**（名称 / baseUrl / 描述）、**环境变量**（变量名 / 变量值 / 描述三列表格，表体可滚动、工具栏"添加变量"）；保存 / 删除按钮固定在页签下方；变量有错时自动切到"环境变量"页签；左侧列表显示变量数；整体加高（最小 560px）。项目设置页与悬浮窗共用
- [x] 19.4 悬浮窗 `EnvironmentConfigDialog` 宽度 860px → `min(1100px, 94vw)`，顶部留白 5vh
- [x] 19.5 `read_lints` 0 错误、`vue-tsc` 58 条（与基线一致）、Vitest 55 例、`npm run build` 退出码 0；后端 `mvn compile` 退出码 0；`design.md` D14、规格 `test-environments`、`verification/*` 已同步
- [ ] 19.6 **本地 `uitest` 库执行迁移 `V20261201` 后重启 platform-service**（开发代理未持有数据库密码）；之后页面验收 E28（页签切换、描述保存回显、悬浮窗尺寸）与 API 实测（创建 / 更新环境带 `variableDesc`）——由项目负责人确认
- [x] 18.7 执行引擎 `npx tsc` 退出码 0、Vitest 7 个文件 **81** 例通过、`npm run build` 退出码 0（dist 已重建，**运行中的引擎需重启**才生效）；前端 `read_lints` 0 错误、`vue-tsc` 全仓 58 条（与基线一致，期间引入的 2 条已消除）、Vitest **50** 例通过、`npm run build` 退出码 0；`design.md`、规格 `recorded-script-placeholder-restore` / `placeholder-editor`、`verification/*` 已同步
- [ ] 18.8 浏览器实测 + 引擎实测：重启引擎后以含 `${paramKey}` 的用例 NLP 执行成功，确认录制脚本含 `${paramKey}` 且不含本次值；CODE 模式换值执行输入新值（E10 / E24）；页面确认"执行"不弹框、"确认执行"弹框（E25）、替换预览高亮与悬浮（E26 / E27）——由项目负责人确认，开发代理未做（页面需登录、执行需大模型）
