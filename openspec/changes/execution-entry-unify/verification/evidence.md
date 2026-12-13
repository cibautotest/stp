# 验证证据：execution-entry-unify

验证日期：2026-12-08　环境：本机（MySQL 3306 / Eureka 8761 / platform-service 8081 / gateway 8080 / 前端 3000），JDK 11。

## 1. 编译与静态检查

| 项 | 命令 | 结果 |
|---|---|---|
| 后端编译 | `mvn -q -pl platform-service -am compile -DskipTests` | 退出码 0 |
| 后端单测（全量） | `mvn -pl platform-service -am test` | 282 例全部通过 |
| 后端单测（本次相关，收尾后重跑） | `-Dtest='CaseExecutionServiceTest,CaseExecutionUrlTest,EnvironmentServiceTest,EnvironmentApiTest,TestCaseControllerCreateTest'` | 退出码 0 |
| 前端类型检查 | `npx vue-tsc --noEmit` | 退出码 0 |
| 前端单测 | `npx vitest run` | Test Files 19 passed / Tests 221 passed |
| 前端 lint | `read_lints`（10 个改动文件） | 0 错误 |

> 项目无 ESLint 配置文件，lint 以 IDE `read_lints` 为准。

## 2. API 实测（`POST/PUT/GET http://localhost:8081/api/platform/...`）

脚本临时生成（`logs/_api-check.cjs`，验证后已删除），结果 15/15 通过：

| # | 用例 | 响应摘要 |
|---|---|---|
| 1 | 新建环境不带 `baseUrl` | 400 `{"error":"环境地址（baseUrl）不能为空"}` |
| 2 | 新建环境 `baseUrl` 为空白 | 400 同上 |
| 3 | 更新环境把 `baseUrl` 清空 | 400 同上 |
| 4 | 更新环境只改名称（不带 `baseUrl`） | 200，`baseUrl` 保持 `https://chat.deepseek.com/` |
| 5 | 被拒绝的更新未落库 | `baseUrl` 未被清空 |
| 6 | 创建临时用例（免登录 + 网址空 + 绑定环境） | 201 |
| 7 | `GET /cases/{id}/final-script` | `targetUrl="${baseUrl}"`，`warnings=[]` |
| 8 | 用例绑定登录账户后再预览 | `targetUrl="https://yaml.example.com/home"`（取 YAML `web.url`，**不是** `${baseUrl}`），`loginMethod` 已注入 |
| 9 | 解绑账户并清空环境后预览 | `targetUrl="https://yaml.example.com/home"` |
| 10 | 清空环境后查用例 | `environmentId=null`（落库） |
| 11 | `GET /cases/{id}/caches` | 200，`{cacheContent:"", shards:[]}` |
| 12 | 清理临时用例 / 登录账户 | 204 / 204 |

未覆盖：「存量空 `baseUrl` 环境回退 YAML + warning」——项目内已无空 `baseUrl` 环境（新校验后也无法再创建），由单测 `previewFinalScript_noLogin_blankUrl_envBaseUrlEmpty_fallsBackToYaml` 覆盖。

## 3. 端到端（真实浏览器 + 真实后端）

脚本：`verification/e2e-browser.cjs`；执行请求在浏览器层拦截（不触发大模型），结果 32/32，退出码 0。明细见 `verification/screenshots/results.json`，截图 `01`–`06`。

| 分组 | 结果 |
|---|---|
| 1.1–1.16 列表页：单一「执行」入口、弹窗内容、执行方式 / 浏览器选择、仅本次生效、可选设为默认、有账户用例默认选中账户、运行日志标题 | 16/16 |
| 2.1–2.2 列表页查看缓存：有缓存打开弹窗（标题为对应用例名），无缓存提示「该用例暂无缓存文件」 | 2/2 |
| 3.1–3.10 详情页：合并按钮、网址选填可保存、弹窗内容一致、执行请求按弹窗选择、换账户 +「后续都用这个账户」 | 10/10 |
| 4.1–4.2 创建页：无环境显示目标网址（必填），选环境后隐藏 | 2/2 |
| 5.1 环境编辑器 `baseUrl` 留空保存被拦截且不落库 | 1/1 |

执行请求体样例：`{"customYaml":"","headless":false,"executionMode":"YAML"}`、`{"executionMode":"NLP","headless":false}`、`{"executionMode":"YAML"}`（设为默认）、`{"loginMethodId":"…"}`（后续都用这个账户）。

## 4. 端到端过程中发现并修复的问题

| 问题 | 处置 |
|---|---|
| 列表页缓存弹窗标题显示为上一次执行确认的用例名（`case-name` 取值顺序错误） | 改为只取 `cacheCaseName`，复测 2.1 通过 |
| 用例清空执行环境未落库（`updateById` 忽略 null，既有缺陷） | 新增 `TestCaseService.clearEnvironment`，red → green（`updateClearsEnvironmentWhenBlankSent`） |
| 有登录账户时 `targetUrl` 的预期写成了「必须为空」 | 核对变更前代码：有账户时同样取 YAML `web.url`；规范与单测描述改为「不回退环境地址，维持变更前行为」 |

## 5. 未执行项

- 真实大模型执行（有头 / 无头实际拉起浏览器）未跑：端到端脚本拦截了执行请求。引擎 `execute-service` 本次未启动、未改动。
- `execution-login-override/verification/e2e-browser.cjs` 重跑超时：该脚本依赖的历史用例 / 登录账户 ID 已不存在，且会真实触发执行。其「换账户」流程已由本脚本 3.8–3.10 覆盖。

## 6. 第二轮验证（用户试用反馈，2026-12-08）

| 项 | 命令 | 结果 |
|---|---|---|
| 后端全量单测 | `mvn -q -pl platform-service -am test` | 无失败（含新增 `stripLineComments` / `skipScriptLineComments` / `parameterTexts_ignoresScriptLineComments`，均先 red 后 green） |
| 前端类型检查 | `npx vue-tsc --noEmit` | 退出码 0 |
| 前端单测 | `npx vitest run` | 20 个文件 230 例通过（新增 `newLoginAccount.test.ts` 11 例、`loginAccount.test.ts` 重写 4 例、`placeholder.test.ts` 新增 1 例） |
| 前端 lint | `read_lints`（12 个改动文件） | 0 错误 |
| 引擎类型检查 | `npx tsc` | 无报错 |
| 引擎单测 | `npx vitest run test/code-recorder-restore.test.ts` | 14 例通过（新增「整行注释里不出现 `${…}`」） |
| 端到端 | `node verification/e2e-browser.cjs` | 43/43，退出码 0 |
| 有头冒烟 | 直连 `POST :3001/execute/async`，`headless:false`，`https://example.com` 一步断言 | 运行期间出现新的可见 Chrome 窗口（`about:blank` → `Example Domain`），6.5 秒执行完成 |

端到端新增项：

| 编号 | 用例 | 结果 |
|---|---|---|
| 3.5b | 录制脚本注释里的 `${name}` 不出现在参数表，`${query}` 仍识别 | 通过 |
| 3.8–3.10 | 换账户不再出现「后续都用这个账户」，账户直接写回用例并落库 | 通过 |
| 3.11–3.16 | 确认框内新建登录账户：登录网址默认为环境地址、未填账号被拦截、保存后写回用例、不改动环境默认账户 | 通过 |
| 4.3 | 创建页首行：用例名称 / 所属目录 / 执行环境 | 通过 |
| 4.4–4.6 | 创建页新建账号：登录网址默认为环境地址，保存后成为 sit 环境默认账户 | 通过（脚本结束后环境默认账户已还原为空） |

已知无关失败：引擎 `tests/logger.test.ts` 有 4 例失败，日志模块及其测试本轮均未改动；引擎单测以单个文件方式运行。

有头排查记录：用户那次执行，平台日志显示请求体 `headless=false`，引擎日志显示 `chromium.launch({ headless: false })`，执行耗时约 9 秒（命中缓存回放），窗口短暂出现后关闭。

## 7. 第三轮验证（定位精度调优项、创建页问号提示，2026-12-08）

| 项 | 命令 | 结果 |
|---|---|---|
| 后端全量单测 | `mvn -q -pl platform-service -am test` | 无失败（新增 `agentTuningPassedToEngine`，先 red 后 green） |
| 前端类型检查 | `npx vue-tsc --noEmit` | 退出码 0 |
| 前端单测 | `npx vitest run` | 20 个文件 233 例通过（新增 `agentTuningPayload` 3 例） |
| 前端 lint | `read_lints`（5 个改动文件） | 0 错误 |
| 引擎类型检查 | `npx tsc --noEmit` | 无报错 |
| 引擎单测 | `npx vitest run test/agent-tuning.test.ts test/code-recorder-restore.test.ts` | 17 例通过（新增 `mergeAgentTuning` 3 例，先 red 后 green） |
| 端到端 | `node verification/e2e-browser.cjs` | 47/47，退出码 0 |

真实链路实测（平台 `POST /execute/cases/{id}` → 执行引擎 `/execute/async`，临时用例：example.com 一步断言，测后删除）：

| 请求 | 结果 |
|---|---|
| `{ replanningCycleLimit: 99 }` | 400 `replanningCycleLimit must be at most 50` |
| `{ headless:true, executionMode:"NLP", deepLocate:true, replanningCycleLimit:3 }` | 200；引擎日志中请求体含 `"deepLocate":true,"replanningCycleLimit":3`，引擎返回 202；执行 `completed`（6.7 秒） |
| `{ headless:true, executionMode:"NLP" }` | 200；请求体 `"deepLocate":null,"replanningCycleLimit":null`，引擎 202；执行 `completed`（6.9 秒） |

端到端新增项：1.5c（定位精度行默认关闭 / 留空，带说明）、1.11b（请求带两项）、3.6b（重新打开后不带）、4.1b（执行环境为问号图标）。

## 8. 第四轮验证（上传标准化、新变量建议、确认框重排、插件调优项，2026-12-08）

| 项 | 命令 | 结果 |
|---|---|---|
| 后端编译 | `mvn -q -pl platform-service -am compile -DskipTests` | 退出码 0 |
| 后端全量单测 | `mvn -pl platform-service -am test` | 299 例，0 失败，0 错误 |
| 前端类型检查 | `npx vue-tsc --noEmit` | 退出码 0 |
| 前端单测 | `npx vitest run` | 234 例通过（新增 `replaceLiteralWithPlaceholder` 1 例） |
| 前端 lint | `read_lints`（改动文件） | 0 错误 |
| 插件脚本 | `node --check scripts/export-test-case.js` | 通过 |
| 端到端 | `node verification/e2e-browser.cjs` | 49/49，退出码 0 |

接口实测（真实模型；临时环境变量与临时用例测后已清理，环境已还原）：

| # | 用例 | 结果 |
|---|---|---|
| B1 | `POST /environments/{id}/variables` 新增变量 | 200，变量出现在环境变量列表 |
| B2 | 重名变量 | 被拒绝，提示名称已存在 |
| B3 | 名称含空格 / 点 / 中括号 | 被拒绝 |
| B4 | 新增 `baseUrl` | 被拒绝（与内置变量重名） |
| C1 | `POST /execute/create-and-execute` 带 `deepLocate:true`、`replanningCycleLimit:4` | 201；引擎日志中请求体含 `"deepLocate":true,"replanningCycleLimit":4` |
| C2 | `replanningCycleLimit: 99` | 400 |
| C3 | 不带两项 | 两项为 `null`，创建成功 |
| A1 | AI 优化：`选择文件 D:\test\合同.pdf 并点击上传按钮` | 改为 `上传文件 D:\test\合同.pdf 到上传按钮`，操作类型 `uploadFile` |
| A2 | AI 优化：步骤含环境里没有的手机号 | 返回 `newVariables`，建议参数名 `mobile`，并在步骤中给出占位符 |

端到端新增项：1.3c（用例与执行环境同行）、1.5c、1.5d（浏览器与定位精度同行，说明文字均为问号图标）。

未覆盖：插件端到端未重跑（插件导出弹窗的界面与请求体只做了脚本语法检查和接口层面的 C1–C3 验证）；上传步骤在真实页面上的执行未跑（AI 优化结果已核对，没有执行生成的脚本）；「加入执行环境」按钮只在接口层面验证了新增变量，界面上点击后的整体流程未做端到端。
