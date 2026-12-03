# 设计：用例参数化与多环境执行

## Context

动机见 `proposal.md`。与方案直接相关的现状与约束：

- **三种执行模式最终由平台侧统一组装请求**：`CaseExecutionService.buildExecuteRequest` 把 `test_cases` 的 `nlp / yamlFlow / script / url`、引用的 `login_methods`（五字段）、项目执行设置拼成 `ExecuteRequest` 发往执行引擎。批量（`BatchExecutionService`）与计划（`PlanExecutionService`）都经 `caseExecutionService.execute(...)` 的重载链；调试走 `DebugExecutionService`；插件走 `CreateAndExecuteService`。
- **请求字段必须四层同步**（`models/test-case.ts` → `queue/interface.ts` → `core/orchestrator.ts` 两处 → `core/worker.ts`），漏一层静默丢失。
- **Midscene 缓存匹配规则是整句指令文本完全相等**（`@midscene/core` `task-cache.js` 的 `matchCache`：`isDeepStrictEqual(item.prompt, prompt)`），且每次执行结束 `cleanUnused` 会删除本次未命中的条目。参数值变化 = 指令文本变化 = 缓存不命中并被清理。
- **缓存 id 来源固定**：`yaml-runner.ts`（`run` / `runNlp`）与 `code-runner.ts` 用 `caseId`，登录阶段用 `login_{loginMethodId}`；用例缓存回传 `PUT /internal/caches/{caseId}` 写 `test_cases.cache_content`（单列）。登录缓存目前只在执行机磁盘上，平台侧下发/回传属 `login-cache-carry` 变更。
- **录制器依赖渲染后的指令文本**：`code-recorder.ts` 的 `stepsFromNlp(nlp, planMap)` 用 NLP 行去 `planMap` 查缓存里的计划，`planMap` 的 key 是 Midscene 执行时的 prompt（即渲染后的文本）；`loadCacheSources(caseId)` 读取 `midscene_run/cache/{caseId}.cache.yaml`。生成的 `stp.fill(selector, '张三')` 的值来自 plan 动作参数，**不是** NLP 文本。
- **STALE 判定**：`CaseContentDigest.digest(testCase) = sha256(nlp + yamlFlow)`，算的是库中原始用例，与下发文本无关。
- **前端编辑器现状**：创建页 NLP 是 `el-input textarea`（`nlpInstruction`）；`AiScriptGeneratorDialog` 的 NLP/YAML 是 `el-input textarea`；详情页 NLP 是原生 `<textarea>`（`nlpText`），YAML 只读 `<pre>`；CODE 脚本用 CodeMirror 6 的 `CodeViewer.vue`；`YamlEditor.vue` 表单模式有一批 `el-input`（`instruction / value / url`）；登录方式表单在详情页弹窗与创建页内联表单各一份。`@codemirror/view` / `@codemirror/state` 目前靠 `codemirror` 元包传递依赖，未显式声明。
- **前端目前没有执行确认弹窗**，单条执行直接调 `POST /platform/execute/cases/{id}`（body `customYaml / headless / executionMode`），批量与计划执行只传 `caseIds` / 无 body。

## Goals / Non-Goals

**Goals:**

- 用例脚本（三种模式）与登录方式中的测试数据可声明为参数，同一脚本在不同环境使用不同数据执行。
- 存量用例/登录方式**零感知**：不含占位符时，请求体、缓存 id、缓存存储、录制脚本与现状逐字节一致。
- 多环境交替执行时，各环境的 Midscene 缓存互不覆盖。
- 参数来源对用户可见：编辑器里能悬停/点击看到每个占位符会被替换成什么、来自哪里。
- 执行可追溯：执行记录保存所用环境与最终解析出的参数值。

**Non-Goals:**

- 数据驱动（多行数据集循环）、项目级参数、占位符函数/表达式、`sensitive` 打码、Chrome 插件内占位符交互、存量数据自动迁移、登录缓存的平台侧下发/回传。

## Decisions

### D1. 数据模型：JSON 列 + 两张新表

| 对象 | 结构 | 理由 |
|---|---|---|
| `test_cases.params` | `JSON`/`TEXT`，`[{"name","defaultValue","desc"}]` | 参数与用例 1:N 强归属、整体读写、无独立 CRUD；独立表只多一次 JOIN |
| `environments` | `id, project_id, name, base_url, variables(JSON), description, created_at, updated_at, deleted` | 环境归属项目，与 `login_methods` 同级；`base_url` 只是 UI 便捷字段，解析时等价于 `variables.baseUrl`（合并进同一张变量表，`variables` 中同名 key 以 `variables` 为准） |
| `test_cases.environment_id` | 可空 | **用例级执行环境**（2026-11-30 调整，见 D6）：仅对该用例生效，空 = 不使用环境 |
| `projects.last_environment_id` | 可空 | 早期"项目共享当前环境"方案的遗留列与接口（`PUT /projects/{id}/last-environment`）：**前端已不再使用**，后端保留不删，是否清理在归档前决定 |
| `execution_record.environment_id / params_snapshot` | 可空 / `JSON` | 排障必需；快照存**最终解析值**而非用户覆盖值 |
| `case_caches` | `case_id, cache_key, content(LONGTEXT), updated_at`，`UNIQUE(case_id, cache_key)` | 只服务含占位符用例；不含占位符的仍写 `test_cases.cache_content`，存量不迁移 |

- 用例删除时同步删 `case_caches`（逻辑删项目前直接物理删缓存行，与现有"删用例清缓存"口径一致，实施时按 `TestCaseService.remove` 现状对齐）。
- 环境删除：把引用它的用例 `test_cases.environment_id` 置空（这些用例之后按"不使用环境"执行）；同时清空遗留的 `projects.last_environment_id`；已产生的 `execution_record` 保留 id，展示时查不到环境名显示"（已删除）"。
- 用例字段 `environment_id` 在**保存用例时校验**（必须存在且属于用例所在项目，否则 400）；**执行时不再校验**——字段指向的环境已不存在（并发删除等极端情况）按"不使用环境"执行，不阻断。

### D2. 渲染位置：执行引擎侧（而非平台侧）

**决定**：平台只做"解析"（算出 `params: Map<String,String>`），引擎在 `worker.ts` 入口做"渲染"。

理由：
1. 录制器需要**同时**拿到渲染后文本（查 planMap）与原始文本（判断该行有哪些占位符），只有引擎两者都在手；平台渲染后原始文本就丢了。
2. 缓存分片（D4）本就要改引擎，"引擎零改动"的收益已不存在。
3. CODE 模式的 `script` 与登录方式五字段同样需要渲染，放在引擎一处收口最简单。

代价：扫描/渲染逻辑 Java 与 TS 各一份。两者都是同一个正则 + Map 查找，用对称的单测用例保证行为一致（同一组输入输出样例写在两边的测试里）。

**替代方案（否决）**：平台渲染、引擎零改动——录制反向还原拿不到原始文本；平台再额外下发 `rawNlp / rawYaml` 又是四个新字段的四层同步，不如把渲染整体挪到引擎。

### D3. 占位符语法与解析契约

- 正则：`\$\$\{([A-Za-z_][A-Za-z0-9_]{0,30})\}|\$\{([A-Za-z_][A-Za-z0-9_]{0,30})\}`（首字符 + 至多 30 位 = 名称最长 31 位）。命中第一组为转义，输出字面量 `${name}`，**不参与解析**；第二组为占位符。
- 名称不合法的 `${...}`（如 `${a b}`、`${1x}`）**不识别为占位符**，原样保留，不告警。
- 单遍替换：先按正则切词，再逐词查表；替换进去的值不再扫描。
- 未解析：原样保留 `${name}`，记入 `unresolved` 列表；引擎日志 `warn`，平台预览接口返回，前端在编辑器标黄、执行弹窗提示。
- **不渲染**参数值本身（值里含 `${}` 就是字面量）。

解析优先级（`ParameterService.resolve`）：

```
values[name] = overrides[name]（非 null）          // 执行时传入
            ?? env.variables[name]（环境存在且含）  // 环境变量（含 baseUrl 合并）
            ?? declared[name].defaultValue         // 用例默认值（null 视为缺省）
```

- `overrides` 中值为 `null`/空串的键视为"未传"（前端留空 = 不覆盖）；一期不支持显式传空字符串。
- `baseUrl` 合并规则：`variables.baseUrl` 优先于 `base_url` 字段；两者皆空则不提供 `baseUrl`。
- 解析结果对**任意**占位符名称生效，不要求用例声明（扁平命名空间）。

**占位符来源分析接口**（供编辑器悬停与执行弹窗使用）：`POST /api/platform/params/resolve`，请求 `{ projectId, environmentId?, params?(声明的参数列表), texts: string[] }`，响应 `{ values: {name→value}, sources: {name→"override"|"env"|"default"}, unresolved: string[], environmentId?, environmentName? }`。前端据此自行着色，不在前端重复实现优先级。

### D4. 缓存按环境分片

**判定是否含占位符**（平台侧，`PlaceholderScanner.containsPlaceholder`）：`nlp / yamlFlow / script / url` 四个字段任一含有效（未转义）占位符，**或**用例引用且启用统一登录的登录方式 `login_url / username / password / steps_nlp / yaml_script` 任一含占位符。

**cacheKey 规则**：

| 条件 | `ExecuteRequest.cacheKey` | Midscene 缓存 id |
|---|---|---|
| 不含占位符 | 不下发（`null`） | `caseId` / `login_{id}`（现状） |
| 含占位符且解析到环境 | `env_{environmentId}` | `caseId__env_{environmentId}` / `login_{id}__env_{environmentId}` |
| 含占位符但用例未设置环境（或所设环境已删除） | `base` | `caseId__base` / `login_{id}__base` |

引擎：`worker.ts` 计算 `cacheId = cacheKey ? \`${caseId}__${cacheKey}\` : caseId`，作为新参数传给 `yaml-runner.run / runNlp`、`code-runner.run`、`runLoginStage`；`code-recorder.loadCacheSources` 也读这个 `cacheId` 对应的缓存文件。

平台：`InternalCacheController.upload` 新增可选查询参数 `cacheKey`——为空走原逻辑写 `test_cases.cache_content`；非空 upsert `case_caches`。下发时 `buildExecuteRequest` 按 `cacheKey` 从 `case_caches` 读 `cacheContent`；`code-recorder` 等读取路径不变。

**登录缓存**：本变更只做 id 分片（`login_{id}__{cacheKey}`），执行机磁盘上各环境各一份、互不清理；平台侧存储待 `login-cache-carry` 实施时按同一 `cacheKey` 约定扩展。

**替代方案（否决）**：参数步骤一律 `cacheable: false`——参数化用例永远走 AI，与平台"缓存降算力"的定位冲突，用户已明确否决。

### D5. 录制脚本反向还原

`CodeRecorder.generateScript` 入参扩展：`nlp`（渲染后）、`rawNlp`（原始）、`yamlScript`（渲染后）、`rawYamlScript`（原始）、`cacheId`、`params`。

规则：
1. 按行索引把原始文本的第 i 行与渲染后第 i 行对应（NLP 模式按 `split('\n')` 后的非空行索引；YAML 模式按 `tasks[].flow` 展平后的步骤索引，`stepsFromYaml` 已按此顺序）。原始行 i 中出现的占位符集合即该步骤的候选集 `candidates = {name → params[name]}`。
2. 生成步骤的 `value` / `file` / `semantic` / `comment` 做还原（`locate` 只用于查定位缓存，保持渲染值）。**整参数精确匹配**：字段与候选值**完全相等**（trim 后）→ 替换为 `${name}`。
3. **按原文对齐的子串还原（2026-11-30 调整）**：整值不匹配时，把"原始行 ↔ 渲染行"逐 token 对齐（文本段字面相等、占位符段后随其参数值；对不上即整体放弃），得到每个占位符在渲染行里的区间。字段在渲染行中出现、且该出现处**完整覆盖**了若干区间时，只把这些区间换成 `${name}`。这样 `@ai` 步骤的语义（`stp.ai(page, '输入${paramKey}')`）、参数值与固定文本拼接的输入值（`'${paramKey}自动化用例'`）都能保留参数化；而 AI 改写过、在渲染行里找不到出处的值（如把"今天"改写成具体日期）不会被误还原；占位符区间只被字段覆盖一部分时放弃（不产生半截占位符）。YAML 模式以 flow item 的 JSON 文本作为对齐文本。
4. 候选集内多个参数同值时，按原始行中的出现顺序取第一个（同值时结果一致，顺序只为确定性）。
5. 还原后的占位符必须以**单引号字符串**形态输出（`'${custName}'`），禁止落在模板字符串反引号内——否则 TS 会把它当变量求值。`emit` 现有字符串输出统一走单引号转义。
6. `stp.goto` 的地址同样还原：`rawTargetUrl` 与渲染后地址可逐段对齐时输出原始写法（如 `'http://host/order/${paramKey}'`），否则输出渲染后地址。
7. 匹配不到的值保持字面量；步骤带输入值但其值未还原、或无输入值的步骤完全没还原时，记 `warn` 日志"录制器：该步骤的参数值未能还原为占位符（CODE 模式将固化本次值）"（不阻断、不新增上报字段）。

CODE 模式执行时，`script` 在 `worker.ts` 与其它字段一起被渲染，`${name}` 被替换为本次值。

**STALE 判定不变**：`dispatched_content_hash` 仍按原始 `nlp + yamlFlow` 计算，与是否参数化无关。

### D6. 环境选择：用例级字段 + 请求优先（2026-11-30 调整）

> 调整原因：首版做成"项目共享当前环境 + 用例列表页下拉"，对项目下所有用例同时生效；用户明确要求**每个用例独立设置测试环境、单条用例单独生效**，不在用例列表上配置。以下为调整后的决定。

- 存储：`test_cases.environment_id`（迁移 `V20261130__add_case_environment_id.sql`），可空。
- 设置入口：**创建页**与**用例详情页**各有"执行环境"下拉（`EnvironmentSelect`），随用例一起保存（创建接口 / `PUT /cases/{id}` 的 `environmentId`；传空串 = 清除）。用例列表页、测试计划页**不再有**环境下拉。
- 执行环境解析优先级：**请求显式指定 > 用例字段 > 无环境**。未设置环境的用例不使用任何环境（参数取用例默认值，`cacheKey = base`），**不再回退项目当前环境**。
- 各入口：
  - 单条执行（列表"执行" / 详情页"执行"）：前端**不带** `environmentId`，后端按用例字段解析——环境被删除时自动按"无环境"执行而不是 400。
  - 调试执行：带创建页表单里选的环境（调试没有用例落库）。
  - 创建即执行：请求里的 `environmentId` 同时写入新用例字段并用于本次执行。
  - 批量与计划执行：前端不带环境，计划内/批量内各用例各用自己的环境；接口仍接受可选 `environmentId`，此时作为"请求显式指定"覆盖所有用例（保留给 API 调用方，页面不使用）。
  - 编辑器预览 / 执行确认框：按用例字段（详情页为草稿值）解析。
- 插件：`create-and-execute` 可选携带 `environmentId`；未携带则用例不使用环境。

### D7. 执行确认弹窗（新建）

新增 `ExecuteConfirmDialog.vue`，内容为"在 **{环境名}** 环境执行"（环境名取自**用例自己的** `environmentId`，用例未设置时显示"该用例未设置环境（参数取用例默认值）"，并提示到用例详情页修改）、未解析占位符提示（黄）、参数表（参数名 / 来源标签 / 值输入框，留空 = 不覆盖）。确认后只以 `params` 调执行接口，不带 `environmentId`（由后端按用例字段解析，见 D6）。取消则不执行。

**触发方式（2026-11-30 调整）**：按用户要求"执行前不要再多一步确认"，**"执行"按钮直接执行**（按用例已保存的环境与参数取值，不带覆盖参数；详情页有未保存改动时先静默保存），确认框改为**独立的"确认执行"按钮**触发——详情页顶部操作区（`CaseMetaBar`，`@confirm-execute`）与用例列表操作列各一个，供用户想先核对环境 / 未解析占位符 / 临时改参时自行点击。弹窗参与解析的文本取**界面当前内容**（与执行时自动保存的一致），不再取已保存内容。批量与计划执行**不弹**此框，也不带环境，各用例按自己的环境执行。

### D8. 编辑器：CodeMirror 6

- 新组件 `PlaceholderEditor.vue`：基于 `codemirror` 元包（`EditorView` + `basicSetup`），`ViewPlugin` 用正则扫描文档生成 `Decoration.mark({ class: 'cm-placeholder-token' })`（高亮 + `cursor: pointer` + 下划线），`hoverTooltip` 显示一行摘要；点击 token 弹出 `PlaceholderPopover`（解析链卡片：执行时传入 → 环境变量 → 用例默认值 → 结果 / 无来源）。props：`modelValue`、`language`（`'text' | 'yaml' | 'typescript'`）、`readonly`、`disabled`、`placeholder`、`rows`（映射为最小高度）、`resolve`（来源分析结果的响应式对象，父组件通过 D3 接口获取后传入；父组件负责防抖 300ms 重新解析）。
- 替换点：创建页 `nlpInstruction`、`AiScriptGeneratorDialog` 的 `editableNlp / editableYaml`、详情页 `nlpText`（原生 textarea）；详情页 YAML Tab 由只读 `<pre>` 改为只读 `PlaceholderEditor`（仍不可编辑，但占位符可点击查看）。
- `CodeViewer.vue`：加 `placeholderResolve` 可选 prop，非空时挂同一个 `ViewPlugin`；新增 `language` 可选 prop（默认 `typescript`，保持现状）。
- 单行/多行 `el-input` 字段（`YamlEditor` 表单的 `instruction / value / url`、登录方式的 `loginUrl / username / password / stepsNlp`、用例的 `url`）：新组件 `PlaceholderInput.vue` = `el-input` + 右侧状态点（无占位符不显示；有未解析显示黄点）+ 悬停/点击状态点弹出同一 `PlaceholderPopover`（列出该字段内全部占位符的来源）。原生 `el-input` 无法对子串做 hover，这是在"不换编辑器"前提下的等价体验。
- `package.json` 显式加入 `@codemirror/view` 与 `@codemirror/state`（版本与 `codemirror` 元包对齐），以及联想补全用的 `@codemirror/autocomplete`（见 D12）；三者均已随 `codemirror` 元包安装，不引入新包。

### D9. 环境配置 UI：一处组件两处挂载

- `EnvironmentEditor.vue`：项目下环境列表（名称 / baseUrl / 变量数）+ 编辑表单（name / baseUrl / variables 键值表）；暴露 `load / reload`。
- 挂载一：项目设置页 `views/project-settings/index.vue` 新增 `el-tabs`，现有表单归"执行设置"Tab，环境编辑组件归"测试环境"Tab。
- 挂载二：`EnvironmentConfigDialog.vue`（`el-dialog`）包裹同一组件，由**创建页 / 用例详情页"执行环境"下拉**末尾的"环境配置"打开；保存成功后 emit `changed`，页面刷新下拉与占位符预览。
- `EnvironmentSelect.vue`：环境下拉（`el-select`，可清除 + 末尾分隔的"环境配置"按钮项），v-model 为 `environmentId`（**只回传给调用方，不自动保存**，由页面随用例保存）；转发 `changed` 事件。

### D10. AI 生成与标准化保留占位符

- `YamlGeneratorService.YAML_SYSTEM_PROMPT` 新增规则：用户步骤中的 `${name}` 形态占位符必须在生成的 YAML `prompt / value` 中**原样保留、不得改写、翻译或替换为具体值**；占位符不视为 `[动态]` 内容。
- `NlpStandardizationService`：AI 路径在提示词中追加同样约束；本地正则降级路径保证不把 `${name}` 拆到两行。

### D11. 存量兼容边界

- 脚本中本来就存在字面量 `${` 的用例（如手写 JS 模板字符串）会被识别为占位符：名称合法但无来源 → 原样保留 + 告警；名称不合法 → 不识别。**不**做上下文识别，接受这一误告警。
- `cacheKey` 为空时，`ExecuteRequest` 序列化结果与现状完全一致（字段为 `null` 不序列化或引擎侧忽略），保证旧版引擎/新版平台混部不出错；反之新版引擎收不到 `params` 时按空表渲染，等价于现状。

### D12. 占位符联想补全（2026-11-30 新增）

**决定**：候选在前端算出，由页面按用例环境**提前加载**，编辑器 / 输入框只接收一个候选数组。

- **候选来源**（`utils/placeholder.ts#buildSuggestions`）：用例当前所选环境的全部变量（`variables`，`baseUrl` 以 `variables.baseUrl` 为准、其次 `baseUrl` 字段）+ 用例已声明的参数；同名只保留环境变量（与解析优先级 环境变量 > 默认值 一致，候选展示的就是实际生效的值）。未选环境时只有用例参数。
- **提前加载**（`composables/usePlaceholderSuggestions.ts`）：按项目一次性取回环境列表（`GET /environments?projectId`，响应含变量表），模块级缓存；切换环境时候选即时变化；`projectStore.environmentsVersion` 变化（任一入口增删改环境）时缓存失效并重新加载。加载失败保留上次结果，不阻断输入。
- **触发判定**（`placeholderQueryAt`）：只看光标所在行、光标之前的文本——末尾必须是"未闭合的 `${` + 合法名称前缀"；`$${` 转义、中间有 `}`、首字符为数字、含非法字符均不触发。换行后自然失效。
- **过滤排序**（`filterSuggestions`）：前缀匹配优先、其次包含，大小写不敏感，组内按字母序，最多 12 条。
- **接受候选**：只替换光标处的名称片段 → 补全为完整名称，光标后没有 `}` 时自动补上；不动其它内容。
- **编辑器**（`placeholder-extension.ts#placeholderCompletion`）：基于 `@codemirror/autocomplete`。有语言对象时（TypeScript / YAML）把补全源挂到**该语言的补全数据**上，与语言自带补全**共存**——在 `${` 内两套提示同时出现、占位符候选排在前面（`boost`），在其它位置仍是原有的代码提示（用户明确要求两套共存）；纯文本没有语言，只能用 `override`，效果等同。`Tab` 接受候选的键位必须排在默认键位之前（CodeMirror 键位越靠前优先级越高），无候选时回落到原有缩进。
- **输入框**（`PlaceholderInput.vue`）：有候选且非密码 / 只读 / 禁用时用 `el-autocomplete`（输入框属性透传给内部 `el-input`，外观与行为不变）。候选项的 `valueKey` 字段直接是"选中后的完整输入内容"，利用 `el-autocomplete` 选中即回填该字段的机制，避免它在回填时把整段内容替换成一个变量名；选中后把光标放到补全结果之后。取候选时必须用组件回传的最新内容（props 在该时刻可能落后一个字符）。
- 密码框不启用联想（避免候选里出现账号类取值的提示）。`package.json` 显式加入 `@codemirror/autocomplete`（已随 `codemirror` 元包安装，不引入新包）。

### D13. 参数替换预览（2026-11-30 新增）

**决定**：在 NLP 编辑器下方直接展示"替换后的内容"，被参数值替换而来的部分高亮，悬浮显示来源；编辑器本身保持占位符写法不变。

- **纯函数** `utils/placeholder.ts#resolvePreview(text, resolution)`：把文本切成三类片段——`text`（原文）/ `replaced`（已替换：`text` + `name` + `source`）/ `unresolved`（无取值的占位符，原样输出）。规则与执行引擎渲染一致（单遍、不递归、`$${name}` 转义按字面量输出）；相邻占位符各自独立分段（一段高亮对应一个来源）。`resolvePreviewText` 为分段拼接的纯文本。
- **来源**：复用页面已有的 `usePlaceholderResolution` 结果（按用例草稿环境解析的 `values / sources / environmentName`），不新增接口；未选项目 / 解析失败时占位符全部按"未解析"展示。
- **组件** `components/common/ResolvedPreview.vue`：文本不含占位符时整体不渲染（不占高度）；头部显示环境名（未选环境时提示取用例默认值）与图例；`replaced` 片段用 `<mark>` 高亮 + `el-tooltip`（"由参数 `${test}` 替换 · 来源：环境变量 · 值：标题名称"），`unresolved` 片段用黄色虚线框并提示"执行时原样输出"；空值显示"（空值）"。
- **入口（2026-12-01 调整）**：不内嵌在编辑器下方，改为**"替换预览"按钮 + 浮窗**。详情页顶部操作区"执行"旁（`CaseMetaBar` `@preview`）与创建页"有头调试"旁各一个按钮，点击后弹出 `el-dialog`（`append-to-body`，760px），内含测试地址 / 测试描述 / YAML 脚本 /（详情页）录制脚本的预览块（各自无占位符时不显示）；全部文本都没有占位符时显示"当前内容没有占位符"空状态。
- **挂载**：用例详情页与创建页（弹窗）。YAML / 录制脚本编辑器本身不加内嵌预览（已有占位符点击卡片与悬浮来源）。

### D14. 环境配置页：分页签 + 变量描述（2026-12-01 新增）

- **变量描述的存储**：`environments` 新增列 `variable_desc`（JSON 对象：变量名 → 描述字符串，`VARCHAR(20000)`）。**不改 `variables` 的格式**——它被占位符解析、引擎下发、联想候选等多处按"变量名 → 值"消费，保持 `{name: value}` 最省事、零回归；描述只是展示信息，单独存放。描述只对仍然存在的变量保留（变量被删时描述一并清掉；更新时未传 `variableDesc` 保持原值）。校验：必须是对象、key 合法、描述 ≤ 200 字符。
- **页签**：`EnvironmentEditor` 表单区改为 `el-tabs`——"基本信息"（名称 / baseUrl / 描述）、"环境变量"（变量名 / 变量值 / 描述三列表格，表体超过 420px 滚动，工具栏放"添加变量"）。保存 / 删除按钮放在页签下方、两个页签都可见；变量校验出错时自动切到"环境变量"页签再提示。
- **尺寸**：悬浮窗宽度 860px → `min(1100px, 94vw)`、顶部 5vh；编辑区最小高度 560px，左侧环境列表最宽 640px。项目设置页复用同一编辑器（受页面宽度约束，自然自适应）。

## Risks / Trade-offs

- [两份渲染逻辑（Java/TS）漂移] → 共用同一组测试样例（转义、嵌套、非法名、未解析、值含 `${}`）写入 `PlaceholderScannerTest` 与 `placeholder.test.ts`，任一新增用例必须两边同步。
- [参数值出现在 Midscene 指令里，每换一个值该步缓存必不命中] → 这是 Midscene 机制决定的；按环境分片后，每个环境内部值稳定，缓存可积累。值每次执行都变的用例（如随机手机号）不应参数化，继续用 `[动态]`。
- [反向还原只命中"整值相等"导致语义 / 拼接值固化] → 2026-11-30 改为按原文对齐的子串还原（D5 第 3 条）；仍无法还原的只剩 AI 改写过的值（如把"今天"改写成具体日期），该值保持字面量，仅影响 CODE 模式下该参数的环境切换，日志告警可见。
- [还原的占位符落在模板字符串反引号内会被 TS 求值] → D5 第 4 条强制单引号输出；`script-diagnostics` 不涉及此处，靠单测覆盖。
- [同一用例在多个环境交替执行需要来回改用例字段] → 按用户决定"不做执行时临时切换"；API 调用方仍可显式传 `environmentId` 覆盖。多环境长期并行跑同一脚本时，建议复制用例各绑一个环境。
- [用例字段指向的环境被删除] → 删除环境时同步清空引用；并发等极端情况下执行按"无环境"进行（报告环境显示"-"），不阻断、不 400。
- [遗留的项目级当前环境接口与列] → 前端已不使用，后端保留；归档前决定删除或保留为 API 能力。
- [`case_caches` 随环境数线性增长] → 缓存文件为 KB 级，环境数个位数，可忽略。
- [环境变量覆盖同名用例参数可能"污染"] → 扁平命名空间的固有风险；编辑器来源提示（蓝标"来自环境"）让用户可见；命名约定由用户自律，不做技术隔离。
- [登录缓存仅分片未上平台] → 纳管节点场景下登录缓存仍会随容器丢失，与现状一致；`login-cache-carry` 实施时按 `cacheKey` 约定补齐。

## Migration Plan

1. 执行迁移 `V20261129__add_case_params_and_environments.sql`（去 BOM 后 source）：建 `environments`、`case_caches`，加 `test_cases.params`、`projects.last_environment_id`、`execution_record.environment_id`、`execution_record.params_snapshot`。全部可空，对存量数据无影响。
2. 执行迁移 `V20261130__add_case_environment_id.sql`（去 BOM 后 source）：`test_cases` 加 `environment_id`（可空）。**未执行该迁移时，保存/执行用例会因列不存在而报错**，必须与新版 platform-service 一起上线。
   同样方式执行 `V20261201__add_environment_variable_desc.sql`：`environments` 加 `variable_desc`（可空）。**未执行时环境的保存与查询会因列不存在而报错**。
3. 部署顺序：SQL（两个迁移）→ platform-service jar → execute-service dist → 前端 dist。引擎与平台必须一起升级（新平台会给引擎发 `params / cacheKey`，旧引擎会忽略字段但不会渲染占位符）。
4. 回滚：前端回退即不产生占位符；后端回退后新增列闲置；引擎回退后含占位符用例会按原文执行（可见失败，不损坏数据）。`case_caches` 表可保留。
