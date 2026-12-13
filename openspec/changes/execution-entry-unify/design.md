# Design: execution-entry-unify

## 决策（主持 agent 收束，三方评审辩论后裁决）

| 决策点 | 结论 | 理由 |
|---|---|---|
| D1 已选环境时网址框 | **完全隐藏**，显示条件 = `needsTargetUrl(loginMethodId) && !caseEnvId`；提交 `url` 在「有登录方式 或 有环境」时为 `undefined` | 遵循用户原话；入口由 D2 兜底，功能不缺失 |
| D2 入口地址回退 | `resolveTargetUrl(caseUrl, envBaseUrl, yamlScript)`：`caseUrl` 非空 → 原样；空且无登录账户 → `"${baseUrl}"` 占位符；环境 `baseUrl` 也空 → 回退 YAML `web.url` + warning；有登录账户且空 → 不回退环境地址，维持变更前行为（取 YAML `web.url`，无则不下发） | 占位符形式保护 CODE 录制脚本 `restoreUrl` 还原；有登录账户时强制导航会跳过登录后重定向页，属无收益回归风险；不放 `applyParameters`（它被 `CreateAndExecuteService` 复用） |
| D3 环境 baseUrl 必填 | `EnvironmentService` 按 `variablesOf` 合并态校验；前端必填 + 格式校验，提交总是带 `baseUrl` | 不加实体 `@NotBlank`，避免存量数据在其它校验路径炸裂 |
| D4 弹窗执行方式 | `headless` / `executionMode` 进 `ExecuteConfirmPayload`，**仅本次生效**，不自动写回用例 / 全局；默认值 = 用例自身模式（空 → NLP）+ 全局 `browserMode`；弹窗提供可选复选框「设为该用例的默认执行方式」（仅在所选项与用例已保存方式不同时出现，默认不勾），勾选才写回 `executionMode` | 弹窗语义是「执行确认」而非「编辑用例」；写回会让列表页临时调试污染用例配置。加可选写回是因为详情页原有的执行方式下拉已随按钮合并移除，否则无法再修改用例默认方式 |
| D5 默认值与日志 | 列表页执行必须传 `executionMode`；保留 `debugging` 单任务保护；终端标题「运行日志」；服务器部署下有头不可见仅提示不阻断 | 修复现状固定 NLP 的缺陷 |
| D6 列表页登录账户栏 | 补 `candidateAccounts` / `loginDecision` 导入与 4 个 props | 与详情页一致 |
| D7 不可用方式 | 弹窗新增 `yamlAvailable` / `codeModeAvailable`；不可用禁用并提示原因；CODE 不可用默认回退 NLP | 避免选了跑不了 |
| D8 查看缓存 | 照搬详情页 `getCaseCaches` + `CacheDialog`；「执行」「查看缓存」「详情」统一为主色链接按钮 | 两页同源；原「查看缓存」为默认灰色，用户反馈看起来不可点击 |

## 辩论纪要

### 冲突项及裁决

| 冲突点 | 各方意见 | 裁决 |
|---|---|---|
| D1 网址框 | 产品：已选环境时显示为选填入口路径；用户原话：不显示 | 隐藏（用户原话优先） |
| D4 写回 | 前端：写回 `executionMode`；产品：仅本次生效 + 可保存默认 | 仅本次生效；「保存为默认」降 P2 |
| D2 登录场景 | 后端：`caseUrl` 空即下发 `${baseUrl}` | 仅免登录时下发 |

### 被驳回 / 降级的意见

| 意见 | 来源 | 处置 |
|---|---|---|
| 已选环境显示「选填入口路径」 | 产品 | 驳回（与用户原话冲突） |
| 弹窗选择写回 `executionMode` | 前端 | 驳回 |
| 「保存为默认」勾选 | 产品 | 实施时以「设为该用例的默认执行方式」可选复选框落地（理由见 D4），交互待用户确认 |
| 列表接口 `cacheContent` 大字段优化 | 后端 | 登记不做 |
| `ExecutionService.executeTestCase` 标 `@Deprecated` | 后端 | 待确认无调用方后再做 |

## 关键实现要点

- `frontend/src/utils/executionOptions.ts`（纯函数，Vitest）：`resolveRunOptions`（默认 headless / 模式 + 不可用回退）、`modeOptionState`（三种方式的可用性与禁用原因）
- `frontend/src/utils/caseEntryUrl.ts`（纯函数，Vitest）：`showEntryUrl(loginMethodId, envId)`、`entryUrlRequired(loginMethodId, envId)`
- `ExecuteConfirmDialog`：payload 增加 `headless` / `executionMode`；新增 props `headless`（默认值）、`executionMode`（默认值）、`yamlAvailable`、`codeModeAvailable`
- `cases/index.vue` 为压缩单行文件：每个替换目标先确认唯一，禁止格式化
- 后端 red 起点：`CaseExecutionUrlTest.fallbackToEnvBaseUrl`

## 假设（已在交付时向用户说明）

1. 已选环境时网址框完全隐藏；需访问特定路径的用例在 YAML `web.url` 中配置
2. 弹窗执行方式仅本次生效
3. 详情页网址改为选填（用例级持久字段，不隐藏）

## 风险与回归点

1. `execution-login-override/verification/e2e-browser.cjs` 按「确认执行」定位按钮，需改为新弹窗流程
2. 有登录账户用例不得回退环境地址，由守卫测试 `previewFinalScript_loginPresent_blankUrl_keepsTargetEmpty` 保护
3. 必须下发 `"${baseUrl}"` 占位符而非字面量，否则 `code-recorder` 无法还原
4. 详情页 `doExecute` 的 dirty → `handleSave(true)` 链路不得把弹窗临时选择写回用例
5. 存量空 `baseUrl` 环境执行时走 YAML `web.url` 回退 + warning

## 实施中追加

- `PUT /cases/{id}` 传 `environmentId:""` 清空环境后未落库（`updateById` 忽略 null）：`TestCaseController.update` 在保存后调用新增的 `TestCaseService.clearEnvironment`（`UpdateWrapper.set("environment_id", null)`）。
- 列表页缓存弹窗的用例名取值顺序错误（会显示上一次执行确认的用例名）：改为只取 `cacheCaseName`。
- 环境只在「免登录 + 网址空 + 用例或请求带环境」时解析，避免无环境的存量用例多一次环境查询；`applyParameters` 增加私有重载复用已解析环境。

## 第二轮决策（用户试用反馈）

| 决策点 | 结论 | 理由 |
|---|---|---|
| D9 确认框新建账户 | 下拉提供「新建登录账户…」，选中后在确认框内展开公共组件 `NewAccountForm`；点「确认执行」时保存并选用，校验不过不保存、不关框 | 用户原话「绕太远了，理解成本太高」；创建页与确认框共用一个表单组件，避免两处不一致 |
| D10 取消「后续都用这个账户」 | `loginDecision` 改为：所选账户与当前生效账户（用例直绑 > 环境默认）不同即写回用例；不再有"仅本次"覆盖 | 用户原话「取消吧，要改用户随时可以对登录账户进行修改」；没改账户时不动用例（包括仍在用环境默认账户的情况） |
| D10b 选「不登录」但环境有默认账户 | 不发起执行，提示先清除环境默认账户 | 没有"仅本次"覆盖后，解绑会回落到环境默认账户，按别的账户执行与用户选择不符 |
| D11 登录网址默认值 | `effectiveLoginUrl(loginUrl, envBaseUrl)`：填了用填的，留空取环境地址；表单打开或环境变化且网址为空 / 仍等于上一个环境地址时自动带出 | 用户要求「任何情况下，新增账户时如果选好环境，登录网址默认填环境 baseUrl」 |
| D12 创建页新建账户写入环境 | 环境没有默认账户（或默认账户已不在项目中）时，把新账户设为该环境默认账户；已有默认账户时不覆盖 | 环境只保存"默认账户引用"；覆盖会改变该环境下其它未绑定账户的用例，风险大 |
| D13 确认框新建账户不改环境 | 只在创建页写入环境，确认框里新建的账户只绑定到当前用例 | 用户只对创建页提出该要求；执行确认时改动环境配置超出预期 |
| D14 `${name}` 误报 | 引擎录制器注释改写（不出现完整占位符写法）；平台 `PlaceholderScanner.stripLineComments` 只去掉整行注释，扫描脚本（参数解析、变量引用索引）与前端确认框都先过滤 | 行尾注释与字符串里的 `//`（如网址）必须保留；只改录制器无法修复已录制的旧脚本 |
| D15 Midscene 调优项 | 确认框新增「定位精度」：`deepLocate` 开关 + `replanningCycleLimit`（1–50，留空默认）。字段名 `deepLocate` / `replanningCycleLimit` 沿用 Midscene 原名，走既有四层同步；YAML 模式下请求值优先于 `agent:` 段；只作用于业务阶段（登录阶段 agent 不变） | 直接映射 Midscene agent 配置，无额外转换；不改默认行为（未改动时请求不带字段） |
| D16 创建页执行环境说明 | 整行提示文字改为字段名旁的问号图标（`el-tooltip`），三列同行后不再占用行高 | 用户要求「变成一个问号跟在执行环境旁边」 |

## 第三、四轮决策（AI 优化、确认框重排、插件调优项）

| 决策点 | 结论 | 理由 |
|---|---|---|

| D17 上传写法标准化 | 新增纯函数 `util/UploadInstruction`：识别上传意图、提取唯一文件路径、清理控件名里的动词（如「点击上传按钮」→「上传按钮」）；`NlpOptimizeService` 提示词加规则 12，并先用 `normalizeUpload` 兜底，失败时保留原文并给出原因；模型不可用时 `markDynamicLocally` 本地识别标准写法 | 不改写法会让模型自由发挥，同一句话每次生成的命令不同；路径不唯一或提取不到时不改写，避免生成错误的文件路径 |
| D18 新变量建议 | `NlpParameterizationService` 输出增加 `newVariables`（名称、原文、理由），服务端逐项校验：原文在步骤中逐字出现、名称符合环境变量规则、不与已有变量或本次参数重名；通过后前端展示「建议参数化」行，点「加入执行环境」调用 `POST /environments/{id}/variables` 写入并替换步骤取值 | 只建议不改写：取值是否要进环境由用户决定，自动写入会改动环境配置；新增变量接口限定英文标识符，与现有 `${a.b}` 路径引用兼容 |
| D19 确认框重排 | 说明文字全部改为字段名旁的问号图标；用例与执行环境同行；浏览器与定位精度同行；新建账户表单展开 / 收起用折叠过渡 | 用户要求按 `ui_improvement.md` 调整；过渡只用在状态切换处，不引入页面级动画 |
| D20 插件调优项 | 插件导出弹窗增加「定位精度」（深度定位开关 + 重规划次数），随 `create-and-execute` 请求体下发；后端 `CreateAndExecuteRequest` 增加同名字段，范围 1–50 | 字段名与平台确认框、引擎一致，复用 D15 的透传链路，不新增转换 |
| D21 JSON 注入 | 本轮只核对现状并产出融合方案（`improvement/json_injection_merged.md`），不实现 | `js_input_imp.md` 的批量填写已在引擎实现；`plugin_imp.md` 涉及插件弹窗、平台接口、环境变量三段，待用户确认 6 个事项后单独立变更 |

未纳入：确认框里是否也把新账户写入环境（待用户确认，见 D13）；JSON 注入的实现（待确认，见 D21）。
