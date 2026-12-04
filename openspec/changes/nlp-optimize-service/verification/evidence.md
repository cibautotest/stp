# Evidence: nlp-optimize-service

验证时间：2026-12-04 17:00~17:25（本机，仅重启 platform-service :8081 加载新代码；环境变量与 `start-platform.bat` 一致，日志 `logs/platform-nlp-optimize.out.log`）

## 编译与单测

```
cd backend; $env:JAVA_HOME = $env:JAVA_HOME_11; mvn -q -pl platform-service -am test
exit=0  surefire: tests=229 failures=0 errors=0 skipped=0
  controller.NlpOptimizeControllerTest      Tests run: 4,  Failures: 0, Errors: 0
  controller.TestCaseControllerCreateTest   Tests run: 2,  Failures: 0, Errors: 0
  service.NlpOptimizeServiceTest            Tests run: 18, Failures: 0, Errors: 0
```

## 红绿记录

```
red  : NlpOptimizeServiceTest 编译失败（NlpOptimizeService 尚不存在）            → green：服务 / 接口 / 模型实现后编译通过
red  : NlpOptimizeServiceTest 9 例失败  "Expected size: 4 but was: 0"
        splitsStepsAndKeepsTokens:87 / tokenLoss…:123 / missingSource…:194 / passthrough…:172
        dynamicMark…:156 / injectedToken…:137 / unknownMethod…:145 / newlines…:203 / appliesExactOnly:245
        根因：optimize 组装完步骤后漏了 result.setSteps(steps)，气泡列表恒为空    → green：Tests run: 18, Failures: 0
red  : inferredWithHighConfidenceStaysOptimized:201
        promptSplitsAcrossControlsAndIgnoresPageName:208
        TestCaseControllerCreateTest.skipsStandardizationWhenOptimized:96        → green：Tests run: 20, Failures: 0
```

说明（如实记录）：
- U9 / U10 / U24 的序列化断言按"先红后绿"执行；U23、U24 的前两个断言与"120s 超时"断言（U2）是修复时一并补的，没有单独观察到红灯。
- 中途两次编译错误（`propose` 重载歧义、`Occurrence` 类型）属于测试代码本身的笔误，不是被测代码的红灯。

## 接口实测（直连 platform-service http://localhost:8081/api/platform，真实模型 qwen3.8-omni-flash）

### 第 1 轮：13 过 1 败 —— 发现超时

```
INFO  rewrite 未打出（请求在 30s 处超时）
FAIL  06a rewrite 200  code=503 {"error":"AI 优化失败: AI request failed: Read timed out"}
PASS  07a full 200  costMs≈34s
```

`ParameterizationAiClient.complete` 固定 30s 超时，对思考型模型的非流式调用不够。处理见 design.md D6（NLP 优化改用 120s）。

### 第 2 轮：23 过 2 败 —— 发现拆步与标记回显问题

```
FAIL  06b rewrite mode/steps  mode=rewrite steps=1
      06 step 1 [aiAct/other] conf=70 status=needs_confirmation issues=[未提供页面名称;未明确输入控件和发送控件的具体名称或位置]
           :: 在对话框中输入${日期}并发送
FAIL  11c flag not echoed  nlpOptimizedProp=True
INFO  12 control create without flag: nlpChangedByStandardize=True
```

两个问题：
1. 模型把"输入 + 发送"合并成 1 个 `aiAct`，且把"未提供页面名称"当成关键缺失（另一次 full 无环境调用里 3 步全部因此待确认）。处理：收紧 Prompt 规则 1（跨控件必须拆步）与规则 5（语义直接对应的控件视为明确提供；缺页面名称不算关键缺失）。
2. `nlpOptimized` 以 `null` 回显在创建响应中。处理：字段加 `@JsonInclude(NON_NULL)`。

### 第 3 轮：25 过 0 败

略（与最终轮输出一致）。

### 最终轮（归档脚本 `api-verify.ps1` 原样运行）：25 过 0 败

```
PASS  01 register probe user  code=201
PASS  02 login  code=200
PASS  03 create project  code=201
PASS  04a create environment  code=201
PASS  04b env variables round-trip  stored={"账号":"admin01","密码":"pw01"}
PASS  05 create directory  code=201
INFO  06 rewrite costMs=30994
PASS  06a rewrite 200  code=200 {"mode":"rewrite","status":"optimized","nlp":"在对话框中输入${日期}\n点击发送按钮",...
PASS  06b rewrite mode/steps  mode=rewrite steps=2
PASS  06c placeholder kept + associated  parameters=日期 paramSteps=1
PASS  06d rewrite does not parameterize  applied=[] suggestions=0
PASS  06e no manual_review step  manualReview=0
PASS  06f segments for highlight  stepsWithParamSegments=1
      06 step 1 [aiInput/input] src=1 conf=90 info=explicit status=optimized issues=[] target=对话框输入框 :: 在对话框中输入${日期}
      06 step 2 [aiTap/click]   src=1 conf=95 info=explicit status=optimized issues=[] target=发送按钮     :: 点击发送按钮
      summary: 共 2 步
INFO  07 full costMs=17848
PASS  07a full 200  code=200 {"mode":"full","status":"optimized","nlp":"在账号输入框中输入 ${账号}\n点击登录按钮",...
PASS  07b full recognizes exact variable  applied=[账号] suggestions=[] warnings=[]
PASS  07c nlp has no leftover raw value after exact apply
      07 step 1 [aiInput/input] src=1 conf=95 info=explicit status=optimized issues=[] target=账号输入框 :: 在账号输入框中输入 ${账号}
      07 step 2 [aiTap/click]   src=2 conf=95 info=explicit status=optimized issues=[] target=登录按钮   :: 点击登录按钮
INFO  08 full-noenv costMs=15303
PASS  08 full without env  code=200 steps=3 applied=[]
      08 step 1 [aiClearInput/input] src=1 conf=95 info=explicit status=optimized issues=[] target=搜索框 :: 清空搜索框
      08 step 2 [aiInput/input]      src=1 conf=95 info=explicit status=optimized issues=[] target=搜索框 :: 在搜索框输入${客户名称}
      08 step 3 [aiTap/click]        src=1 conf=95 info=explicit status=optimized issues=[] target=查询按钮 :: 点击查询按钮
PASS  09 passthrough only  code=200 method=aiAct dynamic=True
PASS  10a blank nlp 400  code=400 {"errors":["nlp: nlp is required"]}
PASS  10b invalid mode 400  code=400 {"error":"mode 必须是 full / rewrite 之一"}
PASS  10c unknown env 400  code=400 {"error":"环境不存在或不属于该项目: no-such-env"}
PASS  10d missing nlp 400  code=400
PASS  11a create with flag  code=201
PASS  11b nlp saved verbatim  saved=在对话框中输入${日期} / 点击发送按钮
PASS  11c flag not echoed  nlpOptimizedProp=False
PASS  11d GET nlp verbatim  code=200 equal=True
INFO  12 control create without flag: code=201 nlpChangedByStandardize=False
CLEAN case -> 204 ×2 / directory -> 204 / environment -> 204 / project -> 204
SUMMARY pass=25 fail=0
```

服务端日志对应行：
```
[NlpOptimize] mode=full,    steps=2, needsConfirmation=0, manualReview=0, applied=1, costMs=17827
[NlpOptimize] mode=full,    steps=3, needsConfirmation=0, manualReview=0, applied=0, costMs=15283
[NlpOptimize] mode=rewrite, steps=1, needsConfirmation=0, manualReview=0, applied=0, costMs=0   ← A09 全透传，未调模型
```

## 模型耗时（非流式，含思考）

| 调用 | 各轮耗时 |
|---|---|
| rewrite `对话框中输入${日期}并发送。` | 超时(>30s) / 51085ms / 17383ms / 30994ms |
| full `输入账号 admin01` + `点击登录按钮` | 34210ms / 15312ms / 17848ms |
| full 无环境 `清空搜索框，输入${客户名称}，点击查询` | 21495ms / 41874ms / 15303ms |

## 数据清理

- 4 个探针账号（`nlpsvc_probe_*`，注册时被强制授权到第一个可见项目）及其 `user_projects` 记录已清除，库内 `users` 恢复为仅 `sysadmin`
- 脚本自建的项目 / 环境 / 目录 / 用例均经接口逻辑删除（`deleted=1`）
