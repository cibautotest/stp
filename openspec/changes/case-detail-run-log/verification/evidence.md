# Evidence: case-detail-run-log

验证时间：2026-12-04 22:45 ~ 23:20（本机环境：Platform :8081 / Gateway :8080 / 引擎 :3001 / 前端 :3000）。浏览器操作通过 `agent-browser` 以 `sysadmin` 登录后在页面会话内完成，接口断言在同一会话内用 `fetch` 调用。

**环境限制**：本次验证期间模型服务对平台与引擎都返回 `HTTP 403`（额度用尽），因此 AI 优化的成功路径与执行的成功结论路径用"页面内拦截 XHR 注入结构一致的响应"的方式验证渲染与交互，下表标"模拟"。失败路径、SSE 实时进度、环境弹窗、登录账户口径都是真实链路。

## 1. 编译与静态检查

| 项 | 命令 | 结果 |
|---|---|---|
| 类型检查 | `node_modules/vue-tsc/bin/vue-tsc.js --noEmit` | `TYPECHECK_EXIT=0` |
| 静态检查 | `read_lints`（17 个改动文件） | `totalCount: 0` |
| 单测（red） | `vitest run src/utils/executionLog.test.ts`（截断与内容类型判断实现前） | `TESTRED_EXIT=1`，4 failed（`clampRunLogLine is not a function`） |
| 单测（red） | `vitest run src/utils/loginAccount.test.ts`（`loginTypeOf` / `resolveDefaultAccount` 实现前） | `TESTRED_EXIT=1`，4 failed |
| 单测（green） | `vitest run`（全量） | `TEST_EXIT=0`，`Test Files 12 passed (12)`，`Tests 159 passed (159)` |

## 2. 运行日志（详情页，真实链路）

点"执行"后按时间采样面板内容：

```
t+0.9s   执行日志 | 3 行 | 收起
         22:58:22 执行任务已提交，任务 ID: ccc6485f-17dd-4353-b2b6-91f3e3a3b5ed
         22:58:22 已连接执行机，开始接收执行进度
         22:58:22 正在执行登录阶段...
t+12s    执行日志 | 5 行   ← 修复前：失败行出现两条（流一条、轮询一条）
         22:58:25 [error] len=299 titleLen=1619 执行失败：登录阶段执行失败: Error(s) occurred in running yaml script: task - 登录: fa…
         22:58:28 [error] len=299 titleLen=1620 执行失败: 登录阶段执行失败: …
```

"登录阶段执行失败"同时说明：这条用例没有直绑账户，后端确实按环境默认账户执行了登录。

双向去重修复后，在列表页重跑同一用例：

```
运行日志（有头调试） | 4 行 | 收起
23:00:41 「P5验收-环境默认账户」有头调试已提交，任务 ID: a33d97f6-65de-456d-85c1-12ed1dd74847
23:00:41 已连接执行机，开始接收执行进度
23:00:41 正在执行登录阶段...
23:00:44 执行失败：登录阶段执行失败: Error(s) occurred in running yaml script: task - 登录: failed to locate element: AI call error: f…
```

## 3. 实测发现并修复的问题

| # | 现象（修复前的实测输出） | 修复 |
|---|---|---|
| 1 | 面板只有 1 行提交记录：`net: /sse/progress?executionId=… 8ms 200`，既无"已连接"也无轮询补的过程行 | 开发代理没有 `/sse`，请求落到 Vite 首页；`curl` 分层探测：引擎与网关返回 `text/event-stream`，`localhost:3000` 返回 `Content-Type: text/html` + `<!DOCTYPE html>`。补代理后三层一致 |
| 2 | 同上：状态码 200 却没有事件流内容 | SSE 客户端校验 `Content-Type`，不是事件流按"未连上"处理并回落到轮询补过程行 |
| 3 | 失败结论两条（流 22:58:25、轮询 22:58:28，文案只差一个全角 / 半角冒号） | 流与轮询双向去重 |
| 4 | 结论行 1600+ 字符的模型原始 403 报错整段塞进日志 | 截到 300 字符，全文放悬停提示 |
| 5 | 详情页"可选 · 留空则登录后停在当前页"标签把网址输入框挤成竖排换行 | 标签精简为"可选" |
| 6 | 1280 宽度下登录标识（带"环境默认 ·"前缀）被右侧按钮压住：`chipRight 617 / opsLeft 618`，改为可收缩后标识只剩 16px | 前导字段包成可收缩区（先省略"项目 / 创建"），标识不收缩。修复后三档实测：`chipW 167 / textClipped 0 / gapToOps 98·95·174` |

## 4. 分层探测 SSE（修复后）

```
$ curl -i http://localhost:3000/sse/progress?executionId=35d775ec-…
HTTP/1.1 200 OK
transfer-encoding: chunked
content-type: text/event-stream
cache-control: no-cache

data: {"type":"connected","executionId":"35d775ec-a2ca-4d53-a047-b583038f2f59"}
```

## 5. AI 优化（详情页）

真实模型：

```
POST /api/platform/nlp/optimize  → 503 {"error":"AI 优化失败: AI request failed: HTTP 403"}   （289ms）
页面：提示"AI 优化失败: AI request failed: HTTP 403"；弹窗显示"本次没有拿到优化结果" + 重试
```

模拟响应（页面内 XHR 拦截，结构与真实接口一致）：

```
t+0.7s  AI 正在优化步骤并识别参数，已等待 0 秒 | 通常需要 1~2 分钟，可以关闭弹窗，结果不会应用
t+2.7s  bubbles: 1 aiAct 打开首页 | 2 aiInput 在首页搜索框输入 ${订单号}（mark=${订单号}） | 3 aiTap 点击首页查询按钮 | 4 aiAssert 验证首页列表第一行的状态为已支付
        summary: 共 4 步，自动参数化 1 项
        notes: 已参数化 订单号 | 建议确认 …「已支付」可能与环境变量 订单状态 相关…
取消    afterCancel = 4 lines; unchanged=true
应用    msgs: ["测试描述已更新，保存后生效"]   nlp: 打开首页 / 在首页搜索框输入 ${订单号} / 点击首页的查询按钮并等待列表刷新 / 验证首页列表第一行的状态为已支付
```

## 6. 详情页保存与登录弹窗

```
点"保存"（目标网址为空，用例有环境默认账户）
msgs: ["保存成功"]
GET /api/platform/cases/2128864797369794561 →
{"nlp":"打开首页\n在首页搜索框输入 ${订单号}\n点击首页的查询按钮并等待列表刷新\n验证首页列表第一行的状态为已支付",
 "url":"","loginMethodId":null,"environmentId":"2128864720777609218"}

登录方式弹窗下拉：… / 不直接绑定（使用所选环境的默认登录账户） / 本地登录 · p5auto 未缓存 / CAS 登录 · p5cas 未缓存 / ➕ 新建登录方式…
```

## 7. 环境弹窗

```
选中环境：环境列表 "P5验收环境 https://p5.example.com/ 1 个变量 · 默认账户 p5auto"；单选 "本地登录*"；默认账户 p5auto
切 CAS：active=["CAS 登录"]，accountText="请选择默认登录账户"；下拉空态 "该项目还没有CAS 登录账号，可在右侧新建"
新建账号：msgs=["账号已创建并设为默认账户，保存环境后生效"]，account="p5cas"
点保存：msgs=["环境已保存"]，接口 defaultLoginMethodId="2128867507573850114"（新建的 CAS 账号）
切本地登录：account="p5auto"
切免登录并保存：defaultLoginMethodId=null；环境列表 "P5验收环境 https://p5.example.com/ 1 个变量"
```

## 8. 列表页

```
登录方式列：[{name:"P5验收-环境默认账户", login:"环境默认 · 本地登录（p5auto）", actions:[详情, 执行, 有头调试, 确认执行, 查看缓存, 删除]}, …]
```

## 9. 分辨率与溢出探测

| 页面 | 1280×720 | 1440×900 | 1920×1080 |
|---|---|---|---|
| 用例详情 `#/detail/:id` | sw=cw=1280 | sw=cw=1440 | sw=cw=1920 |
| 用例管理 `#/cases` | sw=cw=1280 | sw=cw=1440 | sw=cw=1920 |
| 项目设置 `#/project-settings`（测试环境页签） | sw=cw=1280 | sw=cw=1440 | sw=cw=1920 |

截图：`screenshots/{detail,cases,project-settings}_{宽}x{高}.jpg`；过程截图 `screenshots/state-01` ~ `state-07`。

## 10. 验收数据清理

| 数据 | 操作 | 结果 |
|---|---|---|
| 失败执行的报告 ×3（id 15 / 16 / 17） | `DELETE /api/platform/reports/{id}` | 200，报告总数回到 5 |
| 用例 ×2 | `DELETE /api/platform/cases/{id}` | 204 |
| 环境"P5验收环境" | `DELETE /api/platform/environments/{id}` | 204 |
| 登录账户 `p5auto` / `p5cas` | `DELETE /api/platform/login-methods/{id}` | 204 |

清理后复核：登录账户 0 个，环境仅 `sit`（默认账户为空），名称以"P5"开头的用例 0 条。

## 补充：用例管理页不再常驻"等待执行"日志条（2026-12-05）

用户反馈：一进用例管理页，底部就有一条"等待执行"的黑色日志条（`screenshots/cases-noidle.jpg` 为修复后的初始状态）。

改动：
- 日志条只在本次页面里跑过有头调试之后才渲染（`runStatus !== 'idle'`）
- `ExecutionTerminal` 新增 `closable` 属性与 `close` 事件；`useExecutionRunLog` 新增 `clear()`
- 用例管理页关闭日志条时调用 `clearRunLog()`；详情页的运行日志面板不变

单测（红 → 绿）：`frontend/src/composables/useExecutionRunLog.test.ts` 2 例，实现前报 `run.clear is not a function`。

浏览器实测（真实 Chrome + 真实后端，`logs` 已清理，脚本未归档）：

```
PASS A1 用例管理页初始没有"等待执行"条
EXEC_REQ /api/platform/execute/cases/2128679488178868225
TERMINAL_SHOWN text=运行日志（有头调试）
PASS C1 关闭后日志条消失
```

截图：`cases-runlog-shown.jpg`（有头调试后出现，带关闭按钮）、`cases-runlog-closed.jpg`（关闭后）。

检查：`vue-tsc --noEmit` 通过；`read_lints` 三个文件 0 条；前端全量单测 14 文件 186 例通过。
