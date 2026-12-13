# 验收用例：execution-entry-unify

## 单元测试

| 层 | 文件 | 用例 | 覆盖点 |
|---|---|---|---|
| 前端 | `frontend/src/utils/caseEntryUrl.test.ts` | 已选环境隐藏网址框 | D1 |
| 前端 | 同上 | 无环境 + 免登录必填 | D1 回归保护 |
| 前端 | `frontend/src/utils/executionOptions.test.ts` | 模式为空回退 NLP | D4 / D7 |
| 前端 | 同上 | 代码脚本不可用时禁用并回退 | D7 |
| 前端 | 同上 | 默认 headless 取全局 browserMode | D5 |
| 后端 | `CaseExecutionUrlTest` | `fallbackToEnvBaseUrl` | D2 |
| 后端 | 同上 | `fallbackToYaml` / `blankCaseUrlFallback` / `bothEmpty` | D2 回退 YAML |
| 后端 | `CaseExecutionServiceTest` | `previewFinalScript_noLogin_blankUrl_fallsBackToEnvBaseUrl` | D2 |
| 后端 | 同上 | `previewFinalScript_loginPresent_blankUrl_keepsTargetEmpty` | D2 守卫：有登录账户不回退环境地址 |
| 后端 | 同上 | `previewFinalScript_noLogin_blankUrl_envBaseUrlEmpty_fallsBackToYaml` | D2 回退 + warning |
| 后端 | `EnvironmentServiceTest` | `createRejectsEmptyBaseUrl` / `updateRejectsEmptyBaseUrl` | D3 |
| 后端 | `EnvironmentApiTest` | `emptyBaseUrl` | D3 返回 400 |
| 后端 | `TestCaseControllerCreateTest` | `updateClearsEnvironmentWhenBlankSent` / `updateKeepsEnvironmentWhenNotSent` | 清空执行环境落库（实施中发现的既有缺陷） |
| 前端 | `utils/newLoginAccount.test.ts` | 登录网址取值 / 校验 / 请求体转换 / 补充步骤文本 | D11 |
| 前端 | `utils/loginAccount.test.ts` | `loginDecision`：没改不写回、换了写回、环境有默认账户时选"不登录"做不到 | D10 |
| 前端 | `utils/placeholder.test.ts` | `stripLineComments` | D14 |
| 后端 | `PlaceholderScannerTest` | `stripLineComments`（只去整行注释，不动字符串里的 `//`） | D14 |
| 后端 | `TestCaseVariableRefsTest` | `skipScriptLineComments` | D14 |
| 后端 | `CaseExecutionServiceTest` | `parameterTexts_ignoresScriptLineComments` | D14 |
| 引擎 | `test/code-recorder-restore.test.ts` | 整行注释里不出现 `${…}` | D14 |
| 后端 | `CaseExecutionParameterTest` | `agentTuningPassedToEngine` | D15 |
| 引擎 | `test/agent-tuning.test.ts` | `mergeAgentTuning`：请求优先于 YAML、都没有为空 | D15 |
| 前端 | `utils/executionOptions.test.ts` | `agentTuningPayload`：关闭 / 留空 / 越界不下发 | D15 |
| 后端 | `util/UploadInstructionTest` | 上传写法识别与标准化：标准写法原样返回、路径不唯一返回 null、盘符与 UNC 路径、控件名清理（「上传按钮」「附件区」等） | D17 |
| 后端 | `NlpOptimizeServiceTest` | 上传标准化结果映射、失败回退原文 | D17 |
| 后端 | `NlpStandardizationPlaceholderTest` | `localNormalizesUpload`：模型不可用时本地识别标准上传写法 | D17 |
| 后端 | `NlpParameterizationServiceTest` | `newVariables` 建议校验 / 无建议 | D18 |
| 后端 | `EnvironmentServiceTest` | `putVariable`：新增、重名拒绝、非法名称拒绝 | D18 |
| 前端 | `utils/placeholder.test.ts` | `replaceLiteralWithPlaceholder`：按字母数字边界替换、保留已有占位符 | D18 |

## API 实测（第四轮）

| # | 场景 | 输入 | 预期 |
|---|---|---|---|
| B1 | 新增环境变量 | `POST /environments/{id}/variables` | 200，变量写入环境 |
| B2 | 重名变量 | 同上，名称已存在 | 被拒绝 |
| B3 | 非法名称 | 同上，名称含空格 / 点 / 中括号 | 被拒绝 |
| B4 | 与内置变量重名 | 同上，名称 `baseUrl` | 被拒绝 |
| C1 | 插件导出带调优项 | `POST /execute/create-and-execute` `deepLocate:true`、`replanningCycleLimit:4` | 201；引擎请求体含两项 |
| C2 | 次数越界 | 同上 `replanningCycleLimit:99` | 400 |
| C3 | 不带调优项 | 同上 | 两项为 null，创建成功 |
| A1 | 上传写法标准化 | AI 优化 `选择文件 D:\test\合同.pdf 并点击上传按钮` | `上传文件 D:\test\合同.pdf 到上传按钮`，`uploadFile` |
| A2 | 新变量建议 | AI 优化含环境里没有的取值 | 返回 `newVariables`（名称、原文、理由）与步骤占位符 |

## API 实测

| # | 场景 | 输入 | 预期 |
|---|---|---|---|
| A1 | 新建环境不带 / 空白 `baseUrl` | `POST /environments` | 400「环境地址（baseUrl）不能为空」 |
| A2 | 更新环境清空 `baseUrl` | `PUT /environments/{id}` `baseUrl:""` | 400，原值不变 |
| A3 | 更新环境只改名称 | `PUT /environments/{id}` 不带 `baseUrl` | 200 |
| A4 | 免登录 + 网址空 + 环境有 `baseUrl` | `GET /cases/{id}/final-script` | `targetUrl="${baseUrl}"` |
| A5 | 有登录账户 + 网址空 | 同上 | `targetUrl` 取 YAML `web.url`，不是 `${baseUrl}` |
| A6 | 清空用例执行环境 | `PUT /cases/{id}` `environmentId:""` | `environmentId=null` 落库 |
| A7 | 列表页缓存数据源 | `GET /cases/{id}/caches` | 200，含 `cacheContent`、`shards` |

## 端到端用例（`e2e-browser.cjs`）

| # | 场景 | 步骤 | 预期 |
|---|---|---|---|
| 1 | 创建页-无环境 | 不选环境、免登录 | 目标网址框显示且带必填星号（4.1） |
| 2 | 创建页-有环境 | 选择执行环境 | 目标网址框与解析预览隐藏（4.2） |
| 3 | 环境编辑 | 新增环境，`baseUrl` 留空保存 | 提示「请填写环境地址 baseUrl」，不落库（5.1） |
| 4 | 列表页-执行入口 | 点击「执行」 | 操作列仅「详情 / 执行 / 查看缓存 / 删除」；弹窗含用例、环境、登录账户、参数、执行方式、浏览器（1.1–1.5、1.9） |
| 5 | 列表页-执行方式生效 | 选「YAML 脚本执行」执行 | 请求体 `executionMode=YAML`（1.11） |
| 6 | 列表页-有头 | 选「有头」执行 | 请求体 `headless=false`；终端标题「运行日志」（1.11、1.13） |
| 7 | 仅本次生效 | 改选执行方式执行后查用例 | `executionMode` 未变（1.12、3.7） |
| 8 | 设为默认 | 改选执行方式并勾「设为该用例的默认执行方式」 | 写回 `executionMode`（1.14–1.15） |
| 9 | 不可用方式 | 无录制脚本的用例 | 「代码脚本执行」禁用并提示原因（1.7） |
| 10 | 详情页-合并按钮 | 查看操作区并点执行 | 仅「执行 / 替换预览 / 查看缓存 / 保存」，无执行方式下拉（3.1） |
| 11 | 详情页-网址选填 | 网址留空保存 | 标「可选」，可保存（3.2–3.3） |
| 12 | 详情页-换账户 | 选另一个账户并确认 | 不出现「后续都用这个账户」，账户直接写回用例（3.8–3.10） |
| 13 | 列表页-查看缓存 | 分别对有 / 无缓存的用例点击 | 打开弹窗且标题为该用例名；无缓存时提示（2.1–2.2） |
| 14 | 免登录 + 有环境执行 | 网址空用例在环境执行 | 下发 `${baseUrl}`（API A4 + 单测） |
| 15 | 有登录账户回归 | 网址空的有登录账户用例 | 不回退环境地址（API A5 + 单测） |
| 16 | 确认框-新建登录账户 | 下拉选「新建登录账户…」 | 原地展开表单，登录网址默认为环境地址（3.11） |
| 17 | 确认框-新建账户校验 | 账号 / 密码留空点确认执行 | 拦截提示，弹窗不关（3.12） |
| 18 | 确认框-保存并选用 | 填写后点确认执行 | 保存账户（登录网址 = 环境地址），写回用例并执行；不改动环境默认账户（3.13–3.16） |
| 19 | 创建页-首行布局 | 打开创建页 | 用例名称 / 所属目录 / 执行环境三项同行（4.3） |
| 20 | 创建页-新建账号写入环境 | 选环境后新建登录账号并保存 | 登录网址默认为环境地址；环境无默认账户时设为默认账户（4.4–4.6） |
| 21 | 录制脚本注释占位符 | 用例脚本头部注释含 `${name}` | 确认框参数表不出现 `${name}`，代码里的 `${query}` 仍识别（3.5b） |
| 22 | 有头执行 | 直连引擎 `headless:false` 执行最简用例 | 运行期间出现可见 Chrome 窗口，执行完成（冒烟） |
| 23 | 确认框-定位精度 | 查看确认框 | 有深度定位开关、重规划次数输入与「提高准确率」说明，默认关闭 / 留空（1.5c） |
| 24 | 调优项下发 | 开启深度定位、次数填 3 后确认执行 | 请求体带 `deepLocate:true`、`replanningCycleLimit:3`；重新打开后不带（1.11b、3.6b） |
| 25 | 调优项真实链路 | 平台执行接口带调优项执行 example.com 用例 | 次数 99 → 400；带调优项 202 且引擎请求体含两项；不带时两项为 null；执行完成（API 实测） |
| 26 | 创建页-执行环境说明 | 查看创建页 | 字段名旁有问号图标，字段下无整行提示（4.1b） |
| 27 | 确认框-用例与环境同行 | 查看确认框 | 用例与执行环境在同一行（1.3c） |
| 28 | 确认框-浏览器与定位精度同行 | 查看确认框 | 浏览器与定位精度在同一行，定位精度默认关闭（1.5c） |
| 29 | 确认框-说明为问号图标 | 查看确认框 | 字段下方无说明文字，字段名旁有问号图标（1.5d） |

未覆盖：真实业务用例的大模型执行（端到端脚本拦截了执行请求；有头冒烟只跑了 example.com 上的一步断言）；插件导出弹窗界面（只做了脚本语法检查与接口 C1–C3）；「加入执行环境」的界面流程；上传步骤在真实页面上的执行。
