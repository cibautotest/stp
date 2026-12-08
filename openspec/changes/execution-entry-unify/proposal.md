# Proposal: execution-entry-unify

## 为什么改

用户在使用中发现三个问题（原话）：

1. 创建测试，「在没有执行环境时需要必填测试网址，现在这样可以；但有配置执行环境时，就可以不显示测试网址那个框了；在配置执行环境时，baseUrl 必填」
2. 「执行、有头调试、确认执行，这 3 个按钮合并成一个执行按钮吧，但点击时需弹出执行确认框，里面要有截图里的内容 + 有头或无头执行的按钮 + 自然语言执行 / yaml 脚本执行 / 代码脚本执行」，用例详情页同理
3. 列表页「查看缓存无法点击，但是详情页里可以看到缓存」

现状缺口：

- 创建页的网址框只按登录方式决定是否显示，与执行环境无关；环境 `baseUrl` 前后端都不校验必填
- 入口地址 `resolveTargetUrl(case.url, yaml web.url)` 从不取环境 `baseUrl`，隐藏网址框后必须有后端兜底，否则用例无入口
- 列表页「执行」固定按 NLP 跑（丢了用例自身的 `executionMode`），「有头调试」绕过确认框（看不到账户 / 环境信息），「确认执行」又不传执行方式；三入口语义割裂
- 列表页查看缓存走 `GET /cases/{id}/cache`（仅单列 `test_cases.cache_content`，无则回源引擎），详情页走 `GET /cases/{id}/caches`（单列 + `case_caches` 分片），两处数据源不一致

## 改什么

1. **网址框显示规则**：已选执行环境时创建页隐藏测试网址框（与登录方式判断取「或」）；无环境 + 免登录仍必填。详情页网址改为选填，提示「留空则使用执行环境地址」
2. **入口地址回退**：`CaseExecutionService.resolveTargetUrl` 扩展为 `(caseUrl, envBaseUrl, yamlScript)`；用例网址为空且**无登录账户**时下发 `"${baseUrl}"` 占位符；环境 `baseUrl` 也为空则回退 YAML `web.url` 并打 warning；有登录账户时保持现状不下发
3. **环境 baseUrl 必填**：`EnvironmentService` 按 `variablesOf` 合并态校验非空；`EnvironmentEditor` 加必填 + 格式校验，提交总是带 `baseUrl`
4. **执行入口合并**：列表页与详情页的「执行 / 有头调试 / 确认执行」合并为一个「执行」按钮，点击弹出确认框；框内新增「有头 / 无头」与「自然语言 / YAML 脚本 / 代码脚本」选择，选择**仅本次生效**
5. **列表页确认框补齐**：补传登录账户相关 props（候选账户、用例直绑、环境默认、入口网址），与详情页一致；终端标题改为「运行日志」
6. **列表页查看缓存**：改用 `getCaseCaches` + `CacheDialog`，与详情页同源

## 第二轮（用户试用后的反馈）

1. **确认框内新建登录账户**：登录账户下拉提供「新建登录账户…」，原地展开表单，不再跳转项目设置
2. **取消「后续都用这个账户」**：确认框里选了账户直接写回用例，用户随时可以再改
3. **新建账户的登录网址默认值**：选了执行环境时默认取环境 `baseUrl`
4. **创建页布局**：执行环境挪到「用例名称 / 所属目录」同一行
5. **创建页新建账户写入环境**：已选环境下新建账户并保存后，环境没有默认账户时把它设为默认账户
6. **`${name}` 误报**：录制脚本头部注释里的示例写法被当成用例参数（平台扫描与引擎录制器两侧修复）

## 第三轮

1. **创建页执行环境说明**：整行提示改为字段名旁的问号图标
2. **Midscene 调优项**：确认框增加深度定位开关与重规划次数，透传到执行引擎

## 第四轮

1. **上传文件标准化**：AI 优化把「选择文件 … 并点击上传按钮」这类写法改成 Midscene 标准命令 `上传文件 <完整路径> 到<上传控件>`；路径不唯一时不改写
2. **新变量建议**：AI 优化对环境里没有的取值给出「建议参数化」，用户可一键加入执行环境并替换步骤取值
3. **确认框重排**：说明文字改为问号图标；用例与执行环境同行；浏览器与定位精度同行
4. **插件调优项**：插件导出弹窗可选择深度定位与重规划次数
5. **JSON 注入**：核对两份需求文档并产出融合方案（`improvement/json_injection_merged.md`），本轮不实现

## 影响范围

- 后端：`CaseExecutionService`（`resolveTargetUrl` 及调用点、参数扫描忽略脚本整行注释）、`EnvironmentService`（校验、`putVariable`）、`TestCaseService`（变量引用索引）、`util/PlaceholderScanner`（`stripLineComments`）、`util/UploadInstruction`（新增）、`NlpOptimizeService` / `NlpParameterizationService` / `NlpStandardizationService`（上传标准化与新变量建议）、`CreateAndExecuteService` 与 `CreateAndExecuteRequest`（插件调优项）
- 前端：`views/create/index.vue`、`views/cases/index.vue`（压缩单行文件，仅唯一字符串替换）、`views/detail/index.vue`、`components/detail/CaseMetaBar.vue`、`components/common/ExecuteConfirmDialog.vue`、`components/common/NewAccountForm.vue`（新增）、`components/env/EnvironmentEditor.vue`；新增 `utils/executionOptions.ts`、`utils/caseEntryUrl.ts`、`utils/newLoginAccount.ts`；`utils/loginAccount.ts`（`loginDecision` 语义调整）
- 执行引擎：`recorder/code-recorder.ts`（注释中不再出现完整的占位符写法）；`deepLocate` / `replanningCycleLimit` 四层同步
- 插件：`index.html`（导出弹窗「定位精度」）、`scripts/export-test-case.js`（请求体增加两项）
- 无数据库改动

## 不做什么

- 执行方式与有头/无头不自动写回用例 `executionMode` / 全局 `browserMode`（确认框提供可选的「设为该用例的默认执行方式」）
- 不迁移存量空 `baseUrl` 环境（只拦新建 / 更新）
- 不优化列表接口的 `cacheContent` 大字段
- 不改 `ExecutionService.executeTestCase`（旧入口，待确认无调用方后再废弃）
