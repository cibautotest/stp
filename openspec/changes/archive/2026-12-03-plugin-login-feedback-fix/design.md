# Design: 插件登录反馈与清除范围修正

## 关键决策

### 1. 错误分类由 `auth.js` 统一负责（而非 UI 层猜测）

`login()` 返回 `{ success, status?, platformUrl?, error }`：

| 场景 | 判定 | 提示 |
|---|---|---|
| HTTP 401 | 账号/密码确实不匹配 | 「账号或密码错误。请确认该账号已在 {url} 注册」 |
| 非 2xx 且响应体含 `error`/`message` | 平台业务错误 | 直接用服务端文案 |
| 非 2xx 且无 JSON 体（网关/HTML 错误页） | 地址或服务异常 | 「平台响应异常（HTTP {status}），请确认平台地址 {url} 是否正确」 |
| 2xx 但无 `token` | 地址指向的不是 STP 平台 | 「登录响应缺少 token，请确认 {url} 是否为 STP 平台服务」 |
| `AbortError`（12s 超时） | 地址不可达 | 「网络错误：连接超时（12 秒）…」 |
| 其它 fetch 异常 | 服务未启动 / 地址不通 | 「网络错误：无法连接 {url}…」 |

用 `Content-Type` 判断是否 JSON，避免把 HTML 错误页吞成"密码错误"——这是原误报的根因。

### 2. 登录按钮"可点 + 明确提示"优于"静默禁用"

原设计（`plugin-login-platform-url`）用 `disabled` 表达"地址未配置"，副作用是点击零反馈。改为：

- 按钮仅 `_loginBusy` 期间禁用（防重复提交）；
- 地址为空时点击 → `setLoginError('请先填写平台服务地址…')` + 聚焦地址框；
- 地址提示 `#midscene-auth-url-hint` 仍随地址有无常驻显隐，作为静态引导。

### 3. 登录流程状态机

```
handleLogin()
  ├─ _loginBusy? → return（防重入）
  ├─ 地址空 → 提示 + focus，return
  ├─ 账号/密码空 → 提示 + focus 到缺失项，return
  ├─ _loginBusy = true；按钮文案「登录中...」+ disabled；清空错误
  ├─ try: MidsceneAuth 缺失 → 提示重载插件
  │       await login() → 成功：落 token、hideAuthOverlay、showProjectDialog
  │                      失败：setLoginError(真实原因)；网络类 → openUrlConfigDialog()
  ├─ catch: 打印并提示「登录异常：…」（兜住任何同步异常）
  └─ finally: _loginBusy=false、恢复按钮文案/可点、syncAuthLoginButton()
```

`handleUrlConfigSave()` 保存地址后自动重试登录仍走同一入口，超时/不可达时不会死循环（用户需再次触发）。

### 4. 清除按钮：显式白名单，绝不 `clear()`

清除只允许两处写入：

- `midscene_step_log` → `{}`（所有项目的录制步骤）
- `midscene_exported_steps` → `{}`（"已生成用例"指纹，保留清空避免重录步骤被误判为已导出）

登录态（`midscene_auth_token` / `midscene_auth_username`）、平台地址（`midscene_platform_url`）、项目（`midscene_project_list` / `midscene_project_id` / `midscene_project_name`）、表单（`midscene_export_form`）全部不动。确认文案与按钮 title 明示这一点。

## 风险与取舍

- 按钮不再禁用后，地址为空需靠点击提示兜底；提示文案已含示例地址，可接受。
- 401 文案带地址可能较长，登录卡片宽度足够（可换行）。
- 未引入新依赖，未改动协议与存储键。
