# 验证证据：nlp-ai-parameterization

> 执行日期：2026-12-01；环境：本机 Windows，JDK `C:\Program Files\Java\jdk-11.0.32`（本机无 `D:\jdk-11`）。

## 一、后端

| 项目 | 命令 | 结果 |
|---|---|---|
| 编译 | `mvn -q -pl platform-service -am compile -DskipTests` | 退出码 0 |
| 全量单测 | `mvn -pl platform-service -am test` | `Tests run: 148, Failures: 0, Errors: 0, Skipped: 0`，BUILD SUCCESS |
| 其中新增 | `NlpParameterizationServiceTest`（20 例：Exact 10 / Propose 5 / Apply 5）、`ParameterizationControllerTest`（4 例） | 24 例全部通过；red 阶段为编译失败（类未实现），green 后逐条通过 |
| 既有用例说明 | `CaptchaServiceTest.verify_wrongCode` 在首轮全量运行中偶发失败 1 次，单独重跑与后续两轮全量均通过；该类与本变更无关（文件未改动），属时间敏感的既有用例 | 不计入本变更 |

> 教训记录：首轮用 `-q` + 管道过滤时 `$LASTEXITCODE` 不可靠（显示 0 但实际 6 失败 1 错误），之后改为输出到日志文件再按 `Tests run:` / `BUILD` 行判定。

## 二、前端

| 项目 | 命令 | 结果 |
|---|---|---|
| lint | 改动文件 `read_lints`（8 个文件） | 0 错误 |
| 类型检查 | `npx vue-tsc --noEmit` | 58 条，与基线一致；改动文件（`ParameterizeDialog.vue`、`parameterize.ts`、`api/parameterization.ts`、`views/create|detail/index.vue`）0 条 |
| 单测 | `npx vitest run` | 5 个文件 **59 例**通过（新增 `utils/parameterize.test.ts` 4 例；red 阶段模块不存在退出码 1） |
| 构建 | `npm run build` | 退出码 0，`built in 20.94s` |

## 三、API 实测（2026-12-01 15:52）

方式：读取 `start-platform.bat` 的本地凭据（不回显），在 **18181 端口、不注册 Eureka** 启动临时新实例（不触碰 8081 上运行中的旧实例），`Bearer` 登录 `sysadmin`，在项目 `2090356366750982146` 下创建临时环境（`baseUrl=http://10.3.71.5:8080`；变量 `custName=张三`、`account=test`、`baseUrl`；描述 `客户姓名 / 登录账号 / 测试环境地址`），测完删除环境（204）并停止临时实例。

### A01 propose

请求：`POST /api/platform/parameterize/propose`，`nlp = "打开 http://10.3.71.5:8080/order，输入账号 test111，再输入 test，在客户姓名框输入 张三，然后打开 测试环境地址 查看订单"`

响应 200（摘要）：

```
environmentName=AI参数化实测-临时  aiSkipped=[AI request failed: HTTP 400]  items=3
- exact      ${baseUrl}  ← [http://10.3.71.5:8080]  desc=[测试环境地址]  occ=#0 L1  after=[打开 ${baseUrl}/order，…]
- exact      ${account}  ← [test]                   desc=[登录账号]    occ=#0 L1  after=[…再输入 ${account}，…]
- exact      ${custName} ← [张三]                   desc=[客户姓名]    occ=#0 L1  after=[…输入 ${custName}，…]
```

要点：`test111` 中的 `test` 未被匹配（字母数字边界生效），独立的 `test` 命中；`测试环境地址` 未产生 semantic 候选（AI 不可用时按设计不猜测）。

### A02 apply

请求：`selections` = 上述 3 条（各 occurrences=[0]），`yamlScript` 含 `url: http://10.3.71.5:8080/order`、`value: test`、`value: 张三`

响应 200：

```
nlpReplaced=3  yamlReplaced=5
NLP  => 打开 ${baseUrl}/order，输入账号 test111，再输入 ${account}，在客户姓名框输入 ${custName}，然后打开 测试环境地址 查看订单
YAML => url: ${baseUrl}/order … aiInput: 输入账号 ${account} / value: ${account} … aiInput: 输入客户姓名 ${custName} / value: ${custName}
```

空 `selections`：`nlpSame=True yamlSame=True`（逐字节一致），`nlpReplaced=0 yamlReplaced=0`。

### A03 异常分支

| 请求 | 结果 |
|---|---|
| `projectId=nonexistent` | 404 `{"error":"Project not found"}` |
| `environmentId=999` | 400 `{"error":"环境不存在或不属于该项目: 999"}` |

### AI 上游 400 根因（环境配置问题，非本功能缺陷）

临时实例日志：`[Parameterize] AI HTTP 400: {"error":{"message":"The supported API model names are deepseek-flash, deepseek-v4-pro, but you passed DeepSeek-V4-Pro-0813."}}`。

`ai_config.modelName = DeepSeek-V4-Pro-0813` 不是 DeepSeek 当前接受的模型名，**平台所有走 `ai_config` 的 AI 功能（YAML 生成、NLP 标准化、根因分析）都会同样失败**。本功能的降级路径（仅精确匹配 + `aiSkipped` 提示）按设计生效。AI 语义补充（`semantic` / `disambiguate`）的真实模型调用因此**未实测**，仅由 Mock 单测覆盖（U02–U04）；修正模型名后需按 E02 / E06 复验。

## 五、过程流式可见（2026-12-01 17:10，第二次 grill 后）

| 项目 | 命令 | 结果 |
|---|---|---|
| 后端编译 | `mvn -q -pl platform-service -am compile -DskipTests` | 退出码 0 |
| 后端全量单测 | `mvn -pl platform-service -am test` | `Tests run: 160, Failures: 0, Errors: 0`，BUILD SUCCESS（新增 `Streaming` 4 例、`ControllerTest.Stream` 2 例；red 阶段为编译失败） |
| 前端 | `read_lints` / `vue-tsc` / `vitest run` / `npm run build` | 0 错误 / 58 条（基线）/ **63 例**通过 / 退出码 0（`parameterize.test.ts` 新增 4 例，red 阶段 `is not a function`） |

### A04 SSE 实测（18181 临时实例，`curl.exe -N`，真实模型）

环境：临时环境（`custName=张三 / account=test / baseUrl=http://10.3.71.5:8080`，描述 `客户姓名 / 登录账号 / 测试环境地址`）；`ai_config.modelName = deepseek-v4-pro`（负责人已修正此前报错的模型名）。

事件时间线（第一次 25 秒截断的运行 + 第二次完整运行）：

| 事件 | 到达时刻 | 内容摘要 |
|---|---|---|
| `started` | 0s | `parameterization started` |
| `exact` | 立即 | `items=3`（`${baseUrl}` ← `http://10.3.71.5:8080`；`${account}` ← `test`，`test111` 未匹配；`${custName}` ← `张三`），`elapsedMs=9` |
| `variables` | +23ms | 3 个变量：`custName`/`account`/`baseUrl` 均 `valueIncluded=true`（三者值都出现在描述中） |
| `reasoning` × 4839 | 持续约 80s | 思考原文 9799 字（示例开头："用户给了一段测试步骤文本…环境变量有 custName、account、baseUrl…"） |
| `ai` | 第 81s | `verdicts=3`，全部 `accepted=true`：`baseUrl ← 测试环境地址`、`account ← 账号`、`custName ← 客户姓名`；`error=null` |
| `complete` | 第 81s | `items` 3 exact + 3 semantic，`aiSkipped=null` |

要点：
- `exact` 在 AI 返回前 **80 秒**就已到达——这正是"精确匹配先可操作"的价值。
- 第一次运行 `--max-time 25` 得到 `curl exit=28`（截断）但事件序列 `started/exact/variables/reasoning` 已完整到达，验证了流式分阶段推送。
- **实测发现并修正**：AI 把字段标签"账号""客户姓名"也映射为语义候选（会把"输入账号 test111"改为"输入${account} test111"）。这些条目默认不勾选、且在 verdict 表中可见，不会静默生效；已在 system prompt 追加"输入框/控件名称与字段标签不是数据，禁止映射"。修正后的 prompt 未再跑真实模型（临时实例已停），由负责人在 E09 复验。

## 六、缺陷修复：apply 对嵌套变量路径返回 400（2026-12-02）

**现象**：前端确认后调用 `POST /api/platform/parameterize/apply`，`selections[].variable` 为环境变量路径（`贷款[0].参贷人[1].手机号码`）时返回 400，参数化无法落盘。

**根因**：`ParameterizeSelection.variable` 上的 `@Pattern(regexp = "^[A-Za-z_][A-Za-z0-9_]{0,30}$")` 是标识符正则，与 `nested-variable-paths` 引入的路径语法冲突（中文 key / `[]` 下标 / `.` 分隔符全部被判非法）。`propose` 返回的 variable 就是路径，因此 apply 必然被 Bean Validation 拦截。

**修复**：
- `model/ParameterizeSelection.java`：去掉标识符正则，改为 `@Size(max = 200)`（与 `VariablePath.MAX_PATH_LENGTH` 对齐）；
- `controller/ParameterizationController.java`：`apply` 用 `VariablePath.invalidReason` 逐条校验路径语法，非法返回 400 `{"error":"变量路径不合法: …"}`，合法才透传给纯函数。

| 项目 | 命令 / 请求 | 结果 |
|---|---|---|
| 后端编译 | `mvn -q -pl platform-service -am compile -DskipTests` | 退出码 0 |
| 后端全量单测 | `mvn -pl platform-service -am test` | `Tests run: 190, Failures: 0, Errors: 0, Skipped: 0`，BUILD SUCCESS（`ParameterizationControllerTest` 6→9、`NlpParameterizationServiceTest` 27→28） |
| API 实测 | 8091 临时实例（不入 Eureka，`Bearer` 登录 `sysadmin`）+ 用户上报的原始请求体 | **200**：`nlpReplaced=3`、`yamlReplaced=2`；NLP 三处替换为 `${贷款[0].参贷人[1].手机号码}` / `${贷款[1].主贷人.证件号码}` / `${贷款[1].贷款金额}`；YAML 两处同步 |
| 400 分支 | 控制器单测 `Apply.invalidPathVariable`（`a[0]b`） | 400 且 `verify(service, never()).apply(...)` |

> 备注：本机平台以 Docker 容器 `stp-platform` 运行（镜像内是旧 jar），8081 实测仍为 400；验证改用同代码打出的新 jar 临时监听 8091，测完已停并清理临时脚本。容器需重新构建镜像后才生效。

## 七、未验证项

- 页面端到端（E01–E10）：未在浏览器中操作，由项目负责人验收。
- 真实大模型的语义补充质量：受上述模型名配置问题阻塞。
- 执行引擎：本变更无改动，未重跑 `tsc`。
