# Evidence: create-page-simplify

验证时间：2026-12-04 20:50 ~ 21:25（本机环境：`start-platform.bat` 启动的 Platform :8081 / Gateway :8080 / 引擎 :3001 / 前端 :3000，MySQL `stp-mysql`）。浏览器操作通过 `agent-browser` 以 `sysadmin` 登录后在页面会话内完成，接口断言在同一会话内用 `fetch` 调用。

## 1. 编译与静态检查

| 项 | 命令 | 结果 |
|---|---|---|
| 类型检查 | `node_modules/vue-tsc/bin/vue-tsc.js --noEmit` | `TYPECHECK_EXIT=0` |
| 静态检查 | `read_lints`（改动文件） | `totalCount: 0` |
| 单测（red） | `vitest run src/utils/loginAccount.test.ts`（实现前） | `TESTRED_EXIT=1`，`Failed to load url ./loginAccount`（1 failed） |
| 单测（green） | `vitest run`（全量） | `TEST_EXIT=0`，`Test Files 12 passed (12)`，`Tests 144 passed (144)` |

## 2. 统一优化接口

页面会话内直连 `POST /api/platform/nlp/optimize`（`mode=full`，项目"测试"，环境 `sit`）：

```
200 88.2s
{"mode":"full","status":"optimized",
 "nlp":"打开首页\n在首页搜索框输入订单号 20261204001\n点击首页查询按钮\n验证首页列表第一行的状态为已支付",
 "steps":[{"stepId":1,"operationMethod":"aiAct","instruction":"打开首页","status":"optimized", ...},
          {"stepId":2,"operationMethod":"aiInput","instruction":"在首页搜索框输入订单号 20261204001","status":"optimized", ...},
          {"stepId":3,"operationMethod":"aiTap", ...},{"stepId":4,"operationMethod":"aiAssert", ...}],
 "appliedParameters":[],"suggestions":[],"warnings":[],"summary":"共 4 步"}
```

UI 内几次调用的等待时间：`full` 37 秒、`full` 49 秒、`rewrite` 31 秒。

参数化命中（环境"P4验收环境"，变量 `订单号=20261204001`，默认账户 `p4auto`）后页面读取到的气泡与提示：

```
bubbles: 1 aiAct 打开首页 | 2 aiInput 在首页搜索框输入 ${订单号}（mark=${订单号}） | 3 aiTap 点击首页查询按钮 | 4 aiAssert 验证首页列表第一行的状态为已支付
summary: 共 4 步，自动参数化 1 项        notes: 已参数化 | 订单号
```

歧义场景（环境 `sit`：环境地址并入的 `baseUrl` 与用户另建的 `BaseUrl` 同值）只给建议、不自动替换：

```
notes: 建议确认 | ...：「https://chat.deepseek.com/」可能与环境变量 baseUrl 相关，是否参数化请人工确认
```

## 3. 实测发现并修复的问题

| # | 现象（修复前的实测输出） | 修复 |
|---|---|---|
| 1 | 下拉显示占位文字"选择登录账户"，看不出当前是"不用登录" | "不用登录"改用非空哨兵值；修复后 `请选择目录 / 不使用环境 / 不用登录（直接打开目标网址）` |
| 2 | 直接刷新 `#/create` 后 `{"auth":true,"init":true,"n":0,"cur":null,"api":[".../api/platform/auth/me"]}`（没有请求 `/projects`） | `MainLayout` 改为登录态就绪后拉取；修复后 `{"n":2,"cur":"测试","projectApiCalls":1,"envLen":1}` |
| 3 | 点"AI 优化"后提示 `timeout of 60000ms exceeded`（请求库默认 60 秒，模型 88 秒才返回） | 该请求超时放宽到 180 秒；超时提示"AI 优化超时，请稍后重试"；等待提示"通常需要 1~2 分钟" |
| 4 | 点"替换预览"弹窗正文为空 `{"title":"替换预览","body":"","rp":0,"empty":false}` | 目标网址块的显示条件漏改；判断收进 `utils/loginAccount.ts` 并补 5 例单测 |
| 5 | 免登录且未填网址时，要先等 AI 优化完才在确认时报错 | 校验前移到点"创建"时；修复后 `msgs:["请输入目标网址，或选择登录账户"]`、`optimizing:0` |
| 6 | 创建成功后"目标网址"没有清空 | `handleClear` 补目标网址复位 |

## 4. 创建落库

确认弹窗内把第 4 步改为"...已支付且金额大于 0"后点"确认创建"：

```
msgs: ["测试用例创建成功"]   visibleDialog: 0   name: ""   nlp: "\n"   bubbles: 0
GET /api/platform/cases ->
{"id":"2128839658359980034","name":"P4验收-默认账户",
 "nlp":"打开首页\n在首页搜索框输入 ${订单号}\n点击首页查询按钮\n验证首页列表第一行的状态为已支付且金额大于 0",
 "url":null,"loginMethodId":"2128834917638832129","environmentId":"2128838991197208578",
 "executionMode":"NLP","directoryId":"2128836612175396865","description":"创建页重构验收用例：环境默认账户带出 + AI 优化参数化","yamlFlow":null}
```

免登录用例（创建时走 `rewrite`，等待 31 秒）：

```
msgs: ["测试用例创建成功"]   visibleDialog: 0
{"id":"2128840170186702850","name":"P4验收-免登录","nlp":"打开登录页\n验证登录页的页面标题是智能测试平台",
 "url":"http://localhost:3000/#/login","loginMethodId":null,"environmentId":null,"executionMode":"NLP","description":null}
```

下游：`#/cases` 列表包含两条新用例（`true / true`）；`#/detail/2128839658359980034` 的 `hasNlp / hasLogin / hasEnv / hasName` 均为 `true`。

## 5. 执行冒烟（未通过，环境原因）

```
POST /api/platform/execute/cases/2128840170186702850
  -> 200 {"caseId":"2128840170186702850","executionId":"04cc2f3e-2bcd-448f-a4d4-f0b706f89d03"}
GET  /api/platform/execute/04cc2f3e-2bcd-448f-a4d4-f0b706f89d03/status
  -> {"status":"failed","progress":0,"duration":4649,
      "error":"failed to call AI model service (qwen3.8-omni-flash): AI model request failed after 1 retry (2/2 attempts).
               Last error: 403 Free quota exhausted. ... {\"code\":\"AllocationQuota.FreeTierOnly\"}"}
```

平台已把用例正常下发到引擎（带 `url` 与 `nlpOptimized` 标记的新建用例），失败发生在引擎调用大模型这一步，与本次改动无关。

## 6. 分辨率与溢出探测

创建页空表单，6 档视口，`sw` / `cw` 为文档滚动宽 / 可视宽，`mainSW` / `mainCW` 为主内容区，`cardW` 为卡片宽：

| 视口 | sw / cw | mainSW / mainCW | cardW | 侧栏宽 | 截图 |
|---|---|---|---|---|---|
| 1280×720 | 1280 / 1280 | 1210 / 1210 | 880 | 64 | `screenshots/create_1280x720.jpg` |
| 1366×768 | 1366 / 1366 | 1296 / 1296 | 880 | 64 | `screenshots/create_1366x768.jpg` |
| 1440×900 | 1440 / 1440 | 1208 / 1208 | 880 | 232 | `screenshots/create_1440x900.jpg` |
| 1600×900 | 1600 / 1600 | 1368 / 1368 | 880 | 232 | `screenshots/create_1600x900.jpg` |
| 1920×1080 | 1920 / 1920 | 1688 / 1688 | 880 | 232 | `screenshots/create_1920x1080.jpg` |
| 2560×1440 | 2560 / 2560 | 2328 / 2328 | 880 | 232 | `screenshots/create_2560x1440.jpg` |

各档均无横向溢出。过程截图：`screenshots/state-01`（内联新建登录账号）、`state-02`（环境带出默认账户）、`state-03`（AI 优化加载态）、`state-04`（步骤气泡）、`state-05`（参数化结果）、`state-06`（确认创建弹窗）、`state-07`（替换预览）、`state-08`（新建用例的详情页）。

## 7. 验收数据清理

| 数据 | 操作 | 结果 |
|---|---|---|
| 失败执行的报告（id 14） | `DELETE /api/platform/reports/14` | 200，报告总数回到 5 |
| 用例 ×2 | `DELETE /api/platform/cases/{id}` | 204 |
| 目录"P4验收目录" | `DELETE /api/platform/case-directories/{id}` | 204 |
| 环境 `sit` 的默认账户 | `PUT /api/platform/environments/{sitId}` 还原为 `null` | 200 |
| 环境"P4验收环境" | `DELETE /api/platform/environments/{id}` | 204 |
| 登录账户 `p4auto` | `DELETE /api/platform/login-methods/{id}` | 204 |

清理后复核：登录账户 0 个，目录仅"测试目录"，环境仅 `sit`（默认账户为空）。
