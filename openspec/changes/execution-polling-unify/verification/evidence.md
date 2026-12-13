# Evidence: execution-polling-unify

验证时间：2026-12-04 19:00~20:35（本机）。

## 红绿记录

```
frontend: node node_modules/vitest/vitest.mjs run src/utils/executionPolling.test.ts

red   : exit=1  Test Files 1 failed (1)  Tests no tests
         Error: Failed to load url ./executionPolling … Does the file exist?        ← 模块尚不存在

green?: exit=0  Tests 12 passed | 2 failed
         × useExecutionPoller > 轮询进行中 polling 为 true；作用域销毁… → expected true to be false
         × useExecutionPoller > stop() 中止当前轮询                       → expected true to be false
         根因：stop() 里把归属凭证置空，run() 的 finally 判断不到自己，polling 永远停在 true

green : exit=0  Test Files 1 passed (1)  Tests 12 passed (12)                     ← 修复后
```

## 类型检查

```
frontend: node node_modules/vue-tsc/bin/vue-tsc.js --noEmit
第一次 exit=2
  src/stores/cases.ts(163,85):        error TS2339: Property 'error' does not exist on type '… | { kind: "aborted"; … }'
  src/views/create/index.vue(653,33): error TS2339: Property 'error' does not exist on type '… | { kind: "aborted"; … }'
  原因：aborted 结果没有 error 字段，分支未收紧
修复（对 aborted 单独分支）后 exit=0
```

## 全量单测

```
frontend: node node_modules/vitest/vitest.mjs run
Test Files  10 passed (10)
Tests       126 passed (126)      ← 上一次提交为 9 文件 114 例
exit=0
```

## 端到端

19:00~19:40 本机服务全部关闭，未执行。经用户同意后由我启动环境，20:10 起执行。

### 环境启动

```
20:08:21 启动 Docker Desktop；stp-mysql 容器自动恢复，health=healthy
20:08:58 运行 start-platform.bat
端口就绪：8761 @20:09:26 · 8081 @20:09:42 · 8080 @20:09:53 · 3001 @20:10:20 · 3000 @20:10:25
GET http://localhost:3001/health → {"status":"ok"}
经网关登录并访问 /api/platform/auth/me → 200
```

### 测试数据

隔离的项目「轮询验收」（`executeServiceUrl=http://localhost:3001`）/ 同名目录 / 用例「轮询验收-登录页」：
NLP 模式，测试地址 `http://localhost:3000/#/login`，步骤为 4 行 `等待页面出现 …`。验证结束后经接口删除（均 204），产生的 8 条报告经接口删除。

### E1 成功路径 —— 通过

在无头浏览器中以登录态打开详情页，点击"执行"（页面唯一的 primary 按钮），每 350~600ms 采样按钮状态与提示：

```
t=0s   message: 执行任务已提交
t=1s   button -> running（is-loading）
t=13s  message: 执行完成
t=13s  button -> idle
maxSimultaneousToasts=1
```

平台记录：`execution_id=916928f8-… status=SUCCESS duration=10383`。同一用例随后又执行 5 次，均在 13~17 秒内"执行完成"并复位。

### E1 失败路径 —— 通过

把用例测试地址临时改为 `http://localhost:9/#/login`（Chrome 禁用端口），再执行：

```
t=0s   message: 执行任务已提交
t=3s   message: page.goto: net::ERR_UNSAFE_PORT at http://localhost:9/#/login …（引擎原话）
t=4s   button -> idle
```

失败后页面立即弹出引擎返回的错误原文并解除"执行中"，没有等到超时。

### 用户本人的一次执行（旁证）

20:14:12 用户在详情页执行用例「ds登录测试」（`2128679488178868225`）。引擎 16296ms 后返回 `failed`，`error` 为"当前页面为 DeepSeek 登录页，不存在可供输入的对话框……"；平台记录 `FAILED`。页面上实际显示的提示我未观察到。

### E4 任务不存在 —— 平台响应已实测

页面内直接请求：

```
GET /api/platform/execute/no-such-execution/status
HTTP 404   {"error":"Execution task not found or expired"}
```

与 `classifyRequestError` 按 400 / 404 判为确定结论、透出 `error` 的设计一致。轮询器对该响应的处理由单测 U7 覆盖；页面上"点执行后遇到 404"的界面表现未验证（无法在不重启引擎的情况下制造出真实的 404）。

### E2 取消 —— 未验证

尝试让引擎返回 `cancelled`，3 次均未成功：

- `POST /execute/{id}/cancel` 不带 JSON 请求头 → 415
- 带 `{"..."}` 请求头、引擎状态为 `queued` / `running` → 400，响应体为空

原因（`execute-service/src/core/orchestrator.ts` 的 `cancel`）：只有仍在队列中的任务能取消；本机并发为 3，任务登记后立即开始执行，取消窗口极窄。**这是引擎侧现状：用例执行一旦开始就无法取消**，不在本变更范围。

随后尝试用浏览器工具拦截状态接口返回 `{"status":"cancelled"}`，拦截未生效（请求仍到达真实后端）。因此详情页对 `cancelled` 终态的处理只有单测 U4 的证据。

### E3 网络故障 —— 未验证

用浏览器工具中止状态请求，同样未生效（当次运行拿到的是真实执行的"执行完成"，12.6 秒）。未采用"停掉执行机"的方式，因为执行提交本身也会失败，走的不是同一条路径。"连续 3 次失败后提示且无全局弹窗刷屏"只有单测 U6 的证据。

E1 全程 `maxSimultaneousToasts=1`，说明成功路径下轮询没有触发额外的全局错误提示，但这条路径本来就没有错误响应，不能作为"错误时不弹全局提示"的证据。

### 轮询节奏

浏览器工具的请求日志在本环境下始终为空（`No requests captured`），未能从运行时取得"间隔 3 秒、请求不重叠"的直接证据；这两点由单测 U3、U10 覆盖。E1 的 13 秒完成时间与"每 3 秒一次"相符，但只是间接印证。

## 过程记录

- 把验收脚本放进子进程运行时，浏览器命令调用会挂起且无任何输出（前一轮截图任务的后台运行也是同一现象）；改在主 shell 中逐步驱动后正常
- 一次带健康检查的命令把 docker 报错写进了仓库里早已存在的 `$null` 文件（该文件自 `b523ac9` 起被跟踪），已 `git restore` 还原
