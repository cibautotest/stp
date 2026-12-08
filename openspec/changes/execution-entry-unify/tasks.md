# Tasks: execution-entry-unify

## 后端

- [x] 1. red：`CaseExecutionUrlTest.fallbackToEnvBaseUrl`；`CaseExecutionServiceTest` 新增 `previewFinalScript_noLogin_blankUrl_fallsBackToEnvBaseUrl` / `previewFinalScript_noLogin_blankUrl_envBaseUrlEmpty_fallsBackToYaml` / `previewFinalScript_loginPresent_blankUrl_keepsTargetEmpty`
- [x] 2. green：`CaseExecutionService.resolveTargetUrl` 扩展为 `(caseUrl, envBaseUrl, yamlScript)` 并在 `buildExecuteRequest` 传入环境 `baseUrl`
- [x] 3. red：`EnvironmentServiceTest.createRejectsEmptyBaseUrl` / `updateRejectsEmptyBaseUrl`、`EnvironmentApiTest.emptyBaseUrl` 空 baseUrl 返回 400
- [x] 4. green：`EnvironmentService` 按 `variablesOf` 合并态校验 baseUrl 非空
- [x] 4b. 实施中发现：用例清空执行环境未落库 → red `TestCaseControllerCreateTest.updateClearsEnvironmentWhenBlankSent` → green `TestCaseService.clearEnvironment`

## 前端

- [x] 5. red → green：`utils/caseEntryUrl.ts` + Vitest（已选环境隐藏、无环境免登录必填）
- [x] 6. `views/create/index.vue`：网址框显示条件与 `validateNoneUrl`、提交 `url` 同步环境条件
- [x] 7. red → green：`utils/executionOptions.ts` + Vitest（默认模式、不可用回退、默认 headless）
- [x] 8. `ExecuteConfirmDialog.vue`：payload 增加 `headless` / `executionMode`；新增有头/无头与执行方式选择；`yamlAvailable` / `codeModeAvailable` 禁用并提示；有头部署提示；可选「设为该用例的默认执行方式」
- [x] 9. `components/detail/CaseMetaBar.vue`：三按钮合并为「执行」，移除执行方式下拉
- [x] 10. `views/detail/index.vue`：`doExecute` 改取弹窗 payload；网址改选填 + 提示；`urlRequired` / `requireUrl` 放宽
- [x] 11. `views/cases/index.vue`：三按钮合并；弹窗补登录账户 props 与导入；`runConfirmed` 使用 `headless` / `executionMode`；终端标题改「运行日志」
- [x] 12. `views/cases/index.vue`：`viewCache` 改用 `getCaseCaches` + `CacheDialog`
- [x] 13. `components/env/EnvironmentEditor.vue`：baseUrl 必填 + 格式校验，提交总是带 `baseUrl`

## 验证

- [x] 14. 后端 `mvn compile` + 单测通过；前端 `vue-tsc --noEmit` + Vitest 通过；改动文件 `read_lints` 零错误
- [x] 15. API 实测：环境空 baseUrl 返回 400；免登录 + 网址空用例下发 `${baseUrl}`
- [x] 16. `execution-login-override/verification/e2e-browser.cjs` 已同步到新弹窗流程（该脚本的历史夹具已失效，无法重跑；换账户流程由本变更 e2e 3.8–3.10 覆盖）
- [x] 17. 端到端回归（`verification/test-cases.md`）并落 `evidence.md` / `report.md`

## 第二轮（用户试用反馈）

- [x] 18. red → green：`utils/newLoginAccount.ts` + Vitest（登录网址取值、校验、请求体转换）
- [x] 19. red → green：`loginDecision` 去掉"后续都用这个账户"，选了账户直接写回用例；列表页 / 详情页调用方同步
- [x] 20. 新增公共组件 `components/common/NewAccountForm.vue`；创建页改用它，确认框下拉加「新建登录账户…」并原地展开
- [x] 21. 创建页：执行环境移到首行；已选环境下新建账户保存后，环境无默认账户时设为默认账户
- [x] 22. red → green：`${name}` 误报 —— 后端 `PlaceholderScanner.stripLineComments`（参数扫描、变量引用索引）、前端 `stripLineComments`、引擎录制器注释
- [x] 23. 有头执行排查：平台与引擎 `headless=false` 透传正确，直连引擎有头冒烟确认可见 Chrome 窗口
- [x] 24. 回归：后端全量单测、前端 vue-tsc + Vitest + lint、引擎 tsc + 单测、端到端 43/43，更新验证文档

## 第三轮（用户试用反馈）

- [x] 25. 创建页：执行环境的整行提示改为字段名旁的问号图标
- [x] 26. red → green：Midscene 深度定位 / 重规划次数 —— 后端 `ExecutionOptions` 与请求字段（`CaseExecutionParameterTest.agentTuningPassedToEngine`）、引擎四层同步与 `mergeAgentTuning`（`test/agent-tuning.test.ts`）、前端 `agentTuningPayload`（`executionOptions.test.ts`）
- [x] 27. 确认框新增「定位精度」行（开关 + 次数输入 + 一句说明）；真实链路实测与端到端回归 47/47

## 第四轮（AI 优化上传标准化、确认框重排、插件调优项、JSON 注入方案）

- [x] 28. red → green：`util/UploadInstruction` + `UploadInstructionTest`（标准写法原样返回、路径不唯一返回 null、盘符 / UNC 路径、控件名清理）；本地降级 `markDynamicLocally` 识别标准写法（`localNormalizesUpload`）
- [x] 29. `NlpOptimizeService`：提示词规则 12（`上传文件 <完整路径> 到<上传控件描述>`，`operationMethod: uploadFile`）、允许类型加 `uploadFile/downloadFile/assertFile`、`normalizeUpload` 失败时回退原文
- [x] 30. red → green：`NlpParameterizationService` 新增 `newVariables` 建议（逐字出现、`VariablePath` 合法性、重名、与已有变量不重叠）；`NlpOptimizeResult.newParameters`
- [x] 31. red → green：`EnvironmentService.putVariable` + `POST /environments/{id}/variables`（名称限定英文标识符、重名拒绝）
- [x] 32. 前端：`replaceLiteralWithPlaceholder`（字母数字边界、保护已有占位符）；`OptimizeNotes` 「建议参数化」行与「加入执行环境」；创建页与优化弹窗写入环境后替换步骤取值
- [x] 33. `ExecuteConfirmDialog` 重排：说明文字全部改为字段名旁的问号图标；用例与执行环境同行；浏览器与定位精度同行；新建账户表单展开 / 收起过渡
- [x] 34. 插件：导出弹窗增加「定位精度」（深度定位开关 + 重规划次数）；`create-and-execute` 请求体与后端 `CreateAndExecuteRequest` 增加 `deepLocate` / `replanningCycleLimit`，范围 1–50
- [x] 35. 核对 `improvement/js_input_imp.md` 与 `plugin_imp.md`，产出融合方案 `improvement/json_injection_merged.md`（仅方案，未实现）
- [x] 36. 回归：后端全量单测、前端 vue-tsc + Vitest + lint、端到端脚本同步（1.3c、1.5c、1.5d）；更新验证文档
