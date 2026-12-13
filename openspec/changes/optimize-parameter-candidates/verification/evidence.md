# Evidence: optimize-parameter-candidates

## 编译与静态检查

- 后端：`mvn -q -pl platform-service -am test -Dtest=…` 退出码 0
  - `NlpParameterizationServiceTest` Tests run: 31, Failures: 0, Errors: 0
  - `NlpOptimizeServiceTest` Tests run: 21, Failures: 0, Errors: 0
  - surefire 全量汇总：Tests run 238，Failures 0，Errors 0
- 前端：`vue-tsc --noEmit` 退出码 0；`read_lints`（11 个改动文件）0 条诊断
- 前端全量单测：`Test Files 13 passed (13)`，`Tests 184 passed (184)`

## 接口现状

`POST /api/platform/nlp/optimize` 需要调用模型，本次模型账号返回 `403 AllocationQuota.FreeTierOnly`（额度耗尽），真实接口无法返回成功结果；后端行为由单测（Mock 模型客户端）覆盖，前端交互用模拟响应在真实浏览器里验证。

## 浏览器实测（原始输出见 `../execution-login-override/verification/e2e-browser.txt`）

脚本与 `execution-login-override` 共用一次运行，通过 `page.route` 把 `**/api/platform/nlp/optimize` 替换为固定响应；其余请求（登录、用例读写）均为真实后端。

```
PASS D1 推测参数已直接替换进步骤并标"待确认" | 2aiInput待确认在客户名称输入框输入${customer.name}参数${customer.name}是推测结果，点击可更换 | 4aiAssert待确认断言订单金额为${amount}元参数${amount}是推测结果，点击可更换
PASS D1 推测参数带暖色高亮，精确匹配的不带
PASS D1 说明区列出待确认参数
PASS D2 点开下拉：按可能性排序（当前 > 模型判断 > 规则推荐） | customer.name 客户甲 当前 ; customer.shortName 客户甲 模型判断 ; backup.contact 张三 规则推荐
PASS D2 下拉最后一栏是自定义输入
PASS D3 选第二个候选 → 步骤换成 ${customer.shortName} 且不再待确认
PASS D4 非法变量名 → 给出原因，不替换
PASS D4 自定义变量 → 替换成功
PASS D5 应用后写回测试描述 | "打开 ${baseUrl}/order?no=1001\n在客户名称输入框输入${my.custom_var[0]}\n点击查询按钮\n断言订单金额为${amount}元"
```

截图（`screenshots/`）：

- `state-07-optimize-result.png`：推测参数已替换、暖色高亮、"待确认"标记与说明
- `state-08-pick-dropdown.png`：候选下拉（当前 / 模型判断 / 规则推荐 + 自定义输入）
- `state-09-after-custom.png`：换成自定义变量后的气泡

## 补充：模型服务调用失败的提示带原因（2026-12-05）

用户反馈：在「参数配置」改了模型后，点"AI 优化"返回 500。

定位：平台返回的是 503，真正的 500 来自模型服务。用保存的配置直接调用 DashScope（密钥未输出）：

```
model=qwen3.8-omni-flash-realtime
current (saved config): HTTP 500 {"code":"internal_error","type":"internal_error",...}
current + modalities text: HTTP 500 internal_error
current + stream: HTTP 200 + 事件流里夹着 invalid_value / internal_error
qwen-plus (same key): HTTP 403 AllocationQuota.FreeTierOnly（免费额度已用完）
qwen3.8-omni-flash (same key): HTTP 403 AllocationQuota.FreeTierOnly
qwen-vl-plus (same key): HTTP 404 model_not_found
```

结论：`-realtime` 是实时对话模型，不能通过 `/chat/completions` 调用；换成对话模型后同一个 Key 还会遇到免费额度用完。

改动（`ParameterizationAiClient`）：失败提示由 `AI request failed: HTTP 500` 改为"模型服务调用失败：模型 …，HTTP …（上游错误码）：上游消息。排查方向；请到「参数配置」检查 …"，按状态码和错误码给出方向（额度 / API Key / 模型名称 / 模型不支持对话接口）。未配置模型时的提示也改为中文并指向「参数配置」。

单测（红 → 绿）：`ParameterizationAiClientErrorTest` 6 例，实现前编译失败（`找不到符号 describeUpstreamError`）。后端全量 244 例 0 失败。

浏览器实测（真实 Chrome + 真实后端 + 用户当前的模型配置，`screenshots/optimize-error.jpg`）：

```
PASS B1 AI 优化失败提示包含模型名 | AI 优化失败: 模型服务调用失败：模型 qwen3.8-omni-flash-realtime，HTTP 500（internal_error）：An internal error has occured…。模型服务内部错误，常见原因是该模型不支持对话接口（例如 realtime 模型）；请到「参数配置」检查 Base URL、模型名称和 API Key
PASS B1 提示包含 HTTP 状态与上游错误码
PASS B1 提示指出排查方向
```
