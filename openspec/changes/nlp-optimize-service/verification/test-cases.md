# Test Cases: nlp-optimize-service

## 单元测试（JUnit 5 + Mockito，AI 客户端 / 环境 / 参数化全部 Mock，不连库不连模型）

后端全量：`mvn -q -pl platform-service -am test` → 229 个用例，0 失败（本次新增 24 个）。

### `service/NlpOptimizeServiceTest.java`（18 例）

| # | 用例 | 覆盖点 | 方法 |
|---|---|---|---|
| U1 | 一个原始步骤拆成多步；占位符原样保留；rewrite 不调用参数化；分段含参数片段 | 规格 1 / 2 / 6 | `Rewrite.splitsStepsAndKeepsTokens` |
| U2 | 原始步骤文本进入 user prompt；系统提示含占位符保护规则；使用 120s 超时 | 规格 1、超时 | `Rewrite.promptCarriesOriginalSteps` |
| U3 | 占位符在优化中丢失 → 该行回退原文 + `manual_review`，其余步骤保留 | 规格 3 | `Rewrite.tokenLossFallsBackToOriginalLine` |
| U4 | 模型擅自新增占位符 → 回退原文 | 规格 3 | `Rewrite.injectedTokenFallsBack` |
| U5 | 操作类型不在白名单 → 回退 `aiAct` + `needs_confirmation` | 规格 5 | `Rewrite.unknownMethodFlagged` |
| U6 | 动态内容由程序加 `【动态】` 前缀 | 规格 4 | `Rewrite.dynamicMarkAddedByProgram` |
| U7 | `【动态】` / 文件步骤不送模型，原样透传并识别为 `uploadFile` | 规格 4 | `Rewrite.passthroughLinesSkipAi` |
| U8 | 推断且置信度不足 / 置信度 < 70 / 带 issues → `needs_confirmation` | 规格 7 | `Rewrite.uncertainStepsNeedConfirmation` |
| U9 | 推断但置信度 90 → 保持 `optimized` | 规格 7 | `Rewrite.inferredWithHighConfidenceStaysOptimized` |
| U10 | Prompt 要求跨控件拆步、缺页面名称不算关键缺失 | 规格 1 | `Rewrite.promptSplitsAcrossControlsAndIgnoresPageName` |
| U11 | 模型漏掉某个原始步骤 → 该行回退原文 | 规格 3 | `Rewrite.missingSourceLineFallsBack` |
| U12 | 指令内的换行被压成空格（一步一行） | 规格 1 | `Rewrite.newlinesCollapsed` |
| U13 | full：只自动应用 `exact`，`semantic` 进 suggestions；气泡指令取参数化后的文本 | 规格 6 | `Full.appliesExactOnly` |
| U14 | full 无环境 → 不调用参数化 | 规格 6 | `Full.noEnvironmentSkipsParameterization` |
| U15 | full：参数化导致行数变化 → 放弃替换并告警 | 规格 6 | `Full.lineCountChangeAbortsApply` |
| U16 | 模型不可用 / 调用失败 → 抛异常，不返回未优化内容 | 规格 8 | `Failures.aiFailureThrows` |
| U17 | 模型输出不是合法 JSON → 抛异常 | 规格 8 | `Failures.badOutputThrows` |
| U18 | 空输入 → `IllegalArgumentException`（400） | 规格 8 | `Failures.blankRejected` |

### `controller/NlpOptimizeControllerTest.java`（4 例）

| # | 用例 | 方法 |
|---|---|---|
| U19 | 200：透传 nlp / 项目 / 环境 / 模式 | `ok` |
| U20 | 模式缺省原样透传（服务按 full 处理） | `defaultModePassedThrough` |
| U21 | 参数非法 → 400 + `error` | `badRequest` |
| U22 | AI 不可用 → 503，不返回未优化内容 | `unavailable` |

### `controller/TestCaseControllerCreateTest.java`（2 例）

| # | 用例 | 方法 |
|---|---|---|
| U23 | 未带优化标记 → 创建时照常标准化 | `standardizesWhenNotOptimized` |
| U24 | 带优化标记 → 跳过标准化、原样落库、标记不出现在序列化结果中 | `skipsStandardizationWhenOptimized` |

## 接口实测（真实库 + 真实模型）

脚本：`api-verify.ps1`，共 25 个断言。前置：探针账号登录 → 新建隔离的项目 / 环境（变量 `账号=admin01`、`密码=pw01`）/ 目录；结束后经接口删除。

| # | 步骤 | 输入 | 预期 |
|---|---|---|---|
| A01~A05 | 注册 / 登录 / 建项目 / 建环境 / 建目录；环境变量回读 | — | 201 / 200，变量名中文原样存储 |
| A06 | `rewrite`：`对话框中输入${日期}并发送。` | `mode=rewrite` + 环境 | 200；拆为 2 步（`aiInput` + `aiTap`）；`${日期}` 保留并关联到输入步骤；有参数分段；`appliedParameters`、`suggestions` 为空；无 `manual_review` |
| A07 | `full` + 环境：`输入账号 admin01` / `点击登录按钮` | `mode=full` | 200；`账号` 自动参数化（`appliedParameters=[账号]`）；`nlp` 中不再出现 `admin01` |
| A08 | `full` 无环境：`清空搜索框，输入${客户名称}，点击查询` | 不带 `environmentId` | 200；3 步；不参数化；`${客户名称}` 保留 |
| A09 | 全透传行：`【动态】 输入验证码 1234` | `mode=rewrite` | 200（不调模型）；`dynamic=true` |
| A10 | 参数校验：空 nlp / `mode=whatever` / 不存在的环境 / 缺 nlp | — | 均 400 |
| A11 | 创建用例带 `nlpOptimized=true`，nlp 取 A06 的优化结果 | — | 201；响应与详情中的 `nlp` 与提交值逐字一致；响应不含 `nlpOptimized` |
| A12 | 对照：同一份 nlp 不带标记创建 | — | 仅记录标准化是否改写文本，不作断言 |
