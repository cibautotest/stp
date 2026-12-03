# 验证证据：plugin-login-feedback-fix

## A1 语法检查

```
node --check scripts/export-test-case.js  -> export_exit=0
node --check scripts/auth.js              -> auth_exit=0
```

## A2 登录错误分类桩测（临时脚本，已删除）

桩：`global.localStorage.midscene_platform_url = http://10.3.71.237:8081`，逐个替换 `fetch` 后调用 `MidsceneAuth.login('u1','p1')`：

```
[401 JSON] {"success":false,"status":401,"platformUrl":"http://10.3.71.237:8081","error":"账号或密码错误。请确认该账号已在 http://10.3.71.237:8081 注册"}
[500 HTML] {"success":false,"status":500,"platformUrl":"http://10.3.71.237:8081","error":"平台响应异常（HTTP 500），请确认平台地址 http://10.3.71.237:8081 是否正确"}
[200 非 JSON] {"success":false,"status":200,"platformUrl":"http://10.3.71.237:8081","error":"登录响应缺少 token，请确认 http://10.3.71.237:8081 是否为 STP 平台服务"}
[网络不通] {"success":false,"platformUrl":"http://10.3.71.237:8081","error":"网络错误：无法连接 http://10.3.71.237:8081，请检查地址或平台是否已启动"}
[超时] {"success":false,"platformUrl":"http://10.3.71.237:8081","error":"网络错误：连接超时（12 秒），请确认平台地址 http://10.3.71.237:8081 可访问"}
[成功] {"success":true,"token":"tk","user":{"username":"u1"},"platformUrl":"http://10.3.71.237:8081"}
test_exit=0
```

结论：原「任何失败都报用户名密码错误」的兜底已被消除，非 401 失败均带 HTTP 状态与当前地址。

## A3 静态检查

```
read_lints(scripts/export-test-case.js, scripts/auth.js) -> diagnostics: [], totalCount: 0
```

## A4 id 一致性

`index.html` 中 `midscene-auth-platform-url`(1201) / `midscene-auth-url-hint`(1202) / `midscene-auth-login-btn`(1212) / `midscene-auth-error`(1198) 与脚本选择器一致。

## 清除范围核对

`handleClearHistory` 仅写 `midscene_step_log` 与 `midscene_exported_steps`；`scripts/*.js` 中 `localStorage.removeItem` 仅出现在 `clearAuthData()`（登出路径），清除流程不触碰 auth / 平台地址 / 项目键。

## 本地 403 定位（2026-11-25，sysadmin/123456）

插件实测报 403 时，按端口逐一排查（CORS 预检 `Origin: chrome-extension://...` + POST）：

| 地址 | 预检 OPTIONS | POST 登录 |
|---|---|---|
| `http://localhost:8081` | 200，`Access-Control-Allow-Origin` 回显扩展源 | 200，返回 token |
| `http://localhost`（80） | **403**（本机 80 被 docker/wslrelay 占用） | 200（relay 转发） |
| `http://localhost:8080`（网关） | **403**（网关未配 CORS） | 200 |
| `http://localhost:3000`（前端） | 204 但无 ACAO | 200 |

结论：403 与账号密码无关，是平台地址填成了非 `8081` 的端口。`http://localhost:8081` 全链路正常：

```
preflight=200 ACAO=chrome-extension://abcdefghijklmnop
login_user=sysadmin token_len=179
me=sysadmin role=sysadmin
projects_count=1
```

据此补充 `auth.js` 403 专属提示（「平台拒绝访问（HTTP 403）：…可能不是 STP 平台服务，请检查端口，平台服务默认 8081」），并让该提示触发地址配置弹窗；`node --check` 两脚本退出码 0、`read_lints` 0 诊断。

## 未覆盖

- M1–M8 浏览器手工路径未执行（需加载扩展后人工验证）。
