# 验证证据：nlp-optimize-workbench

## 1. 后端编译

```
cd backend
$env:JAVA_HOME = "C:\Program Files\Java\jdk-11.0.32"   # 本机 JDK11，D:\jdk-11 不存在
mvn -q -pl platform-service -am compile -DskipTests
→ EXIT=0
```

## 2. 后端单测（全量）

```
mvn -pl platform-service test
[INFO] Tests run: 317, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
MVN_EXIT=0
```
其中 `NlpOptimizeStreamingTest` 6 条全绿（日志可见 `mode=rewrite … applied=0` 与 `mode=full … applied=1` 两次运行）。

## 3. 前端单测（全量）

```
cd frontend
npx vitest run
Test Files  23 passed (23)
     Tests  252 passed (252)
```
新增 `optimizeReplacement.test.ts`（10 条）与 `sseStream.test.ts`（5 条）全绿。

## 4. 前端类型检查与构建

```
npm run type-check   →  vue-tsc --noEmit 无输出（0 错误）
npm run build        →  ✓ built in 43.79s
```
改动文件的 `read_lints`：0 条诊断。

## 5. API 实测（新构建实例 :8091，真实模型）

请求（JWT 由本地开发密钥签发；body 为 UTF-8 字节）：

```powershell
curl.exe -N -X POST 'http://localhost:8091/api/platform/nlp/optimize/stream' `
  -H 'Content-Type: application/json' -H "Authorization: Bearer $token" `
  -H 'Accept: text/event-stream' --data-binary "@sse-body.json"
```

响应事件序列（222KB，reasoning 增量占绝大部分）：

```
event:started | event:stage | event:stage | event:reasoning ×N |
event:steps | event:stage | event:parameterize | event:complete
```

关键负载：

| 项 | 实测值 |
|---|---|
| `stage(exact)` | `elapsed=25ms, items=2`（毫秒级预览，用户等待期间中栏已可用） |
| `stage(rewrite)` | `elapsed=35ms` 开始 |
| `stage(parameterize)` | `elapsed=34541ms`（模型耗时，期间左栏持续出字） |
| `steps.result.nlp` | `打开贷款申请页面 / 在贷款申请页面主贷人姓名输入框中输入测试主贷甲 / …输入00000000001 / 点击贷款申请页面的查询按钮` —— **取值保持原样，无 `${}`** |
| `result.appliedParameters` | 空（流式路径不自动参数化） |
| `parameterize.items` | `测试主贷甲 → 贷款[0].主贷人.姓名 (exact, 1 处)`、`00000000001 → 贷款[0].主贷人.手机号码 (exact, 1 处)` |
| `complete.optimizeId` | `2132030427136606210`（采纳统计链路可用） |
| `result.nlp == steps.nlp` | true |

本地精确匹配接口：

```
POST /api/platform/parameterize/propose/local
elapsedMs≈2.3s（含建连，无模型调用） items=1 kind=exact
```

流式错误通道：

```
event:error
data:环境不存在或不属于该项目: 2127691091434041345
```
（用 deleted=1 的历史环境 id 触发，证明错误走 SSE 事件而不是断连。）

## 6. 步骤拆分回归的排查与修复（第二轮）

**现象**：用户反馈"上一版会把长段落拆成多步，现在没有了"。

**定位**：`docker logs stp-platform` 里用户那次运行记录 ——

```
[NlpOptimize] mode=rewrite, steps=1, needsConfirmation=0, manualReview=1, costMs=74632
```

`steps=1 + manualReview=1` 说明整行回退成了原文（`fallbackStep`），不是"没拆分逻辑"，而是**该行所有候选步骤都被判无效**。

**代码根因**：

1. `parseSteps` 直接丢弃 `sourceIndex <= 0` 的步骤 —— 模型把编号写成自身输出序号或不填时，整行没有任何可用步骤；
2. `buildStepsFromRaw` 里只要有一条空指令就整行回退，已拆好的步骤一起作废。

**修复后实测**（新构建 :8091，单行 8 个动作的长段落）：

```
steps=6
  [1] aiAct     optimized | 打开贷款申请页面
  [1] formFill  optimized | 批量填写：输入[主贷人姓名]=测试主贷甲；输入[手机号码]=00000000001；输入[证件号码]=TEST-MAIN-001
  [1] aiTap     optimized | 点击贷款申请页面的查询按钮
  [1] aiWaitFor optimized | 等待贷款申请页面的查询结果加载完成
  [1] aiTap     optimized | 点击贷款申请页面第一条记录的详情按钮
  [1] aiAssert  optimized | 验证详情页出现贷款编号TEST-LOAN-001
```

后端单测：`Tests run: 320, Failures: 0, Errors: 0`（新增 A7/A8/A9 三条）。
前端：`vue-tsc --noEmit` 0 错误、`read_lints` 0 诊断、`npm run build` ✓ 35.22s。

## 7. 真实案例：整段描述报「批量填写步骤不符合语法」（第二轮修复）

**用户输入**（一整段，无换行）：

```
在用户名输入框输入sysadmin，在密码输入框输入随机字符串，点击登录。登录成功后点击左侧导航栏 创建测试。
用例名称框输入00000000003。用例编号输入框输入TEST-MAIN-002。测试指令（NLP）输入框输入跳转到百度。用例描述输入框输入testtesttest。
```

**修复前**（:`8091` 实测）：`steps=1`，整段原文 + `manualReview`，issue = 「AI 返回的批量填写步骤不符合「批量填写：输入[字段]=值」语法，已保留原步骤」。

**日志抓到的模型原始输出**：

```
批量填写：输入用例名称框=00000000003；输入用例编号输入框=TEST-MAIN-002；输入测试指令（NLP）输入框=跳转到百度；输入用例描述输入框=testtesttest
```

即模型没写方括号，而 `normalizeLenient` 的「无方括号时字段名含动作词就拒绝」把字段名里的「输入」（`用例编号输入框`、`测试指令（NLP）输入框`）当成了动作词。

**修复后**（同一输入、同一实例重启后实测）：

```
steps=6
  [1] aiInput   optimized | 在用户名输入框输入sysadmin
  [1] aiInput   optimized | 【动态】在密码输入框输入随机字符串
  [1] aiTap     optimized | 点击登录按钮
  [1] aiAssert  optimized | 验证登录成功
  [1] aiTap     optimized | 点击左侧导航栏的创建测试
  [1] formFill  optimized | 批量填写：输入[用例名称框]=00000000003；输入[用例编号输入框]=TEST-MAIN-002；
                            输入[测试指令（NLP）输入框]=跳转到百度；输入[用例描述输入框]=testtesttest
```

后端单测：`Tests run: 322, Failures: 0`（`FormFillInstructionTest` 新增 2 条：界面名词字段名、取值被塞进下一个动作）。

## 8. 证据缺口

- 浏览器端三栏交互未做端到端验证：本机 8080/8081 由 Docker/WSL 承载（进程为 `com.docker.backend.exe` / `wslrelay.exe`），未替换为新代码，`:3000` 前端也没有运行；因此 D1–D5 只有逻辑层证据（单测 + 类型检查 + 构建），没有截图。
- 采集的原始 SSE 报文（`logs/sse-out.txt`，222KB）为临时文件，已按规则不纳入版本库。
