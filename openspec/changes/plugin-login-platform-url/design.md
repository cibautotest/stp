# Design: 插件登录页平台地址

## D1 地址存储与“是否已配置”的判定

沿用既有存储键 `midscene_platform_url`，新增三个小函数收敛读写：

```js
getStoredPlatformUrl()   // 只读 localStorage，不回落默认值（空字符串表示未配置）
normalizePlatformUrl(raw) // 去空白；无 "://" 前缀时补 "http://"
savePlatformUrl(url)     // 写 localStorage
```

**关键**：判定“已配置”看 localStorage 是否有值，而不是 `getPlatformUrl()`（后者会回落内置默认值）。这样默认值只服务已登录后的接口调用，不再让登录页“看起来配过”。

## D2 登录按钮状态由输入框驱动

`syncAuthLoginButton()` 单一职责：读输入框 → 归一化 → 有值则启用按钮并隐藏提示，无值则禁用并显示提示。

触发点：页面初始化/登录页显示（`showAuthOverlay`）、输入 `input`、失焦 `blur`、地址弹窗保存后。

按钮禁用视觉依赖既有样式 `#midscene-auth-login-btn:disabled`（灰底 + not-allowed），无需新增。

## D3 登录前置校验，失败不打断输入

`handleLogin()` 在读取账号密码之前先处理地址：

1. 归一化输入框值；
2. 为空 → 顶部错误条提示「请先配置平台服务地址」、聚焦地址框、调用 `syncAuthLoginButton()`，直接 return；
3. 非空 → `savePlatformUrl()` 写入，再走原有登录逻辑。

选择“点登录时再保存”而非“每次输入即保存”，理由：避免用户输入半截地址（如 `10.3.71.`）就写进存储，导致其他链路拿到无效地址。

## D4 恢复登录态不再猜默认地址

`tryRestoreAuth()` 开头加 `if (!getStoredPlatformUrl()) return false;`。

理由：未配置时用内置默认地址请求 `/auth/me`，要么超时要么打到别的机器，还会误清 token（`clearAuthData`）。未配置即视为未登录，直接展示登录页。

## D5 与原地址弹窗的关系

保留“连接平台失败”弹窗（网络错误兜底），其保存在写入 localStorage 后额外调用 `hydrateAuthPlatformUrl()`，让登录页地址框与按钮状态立刻同步，用户关掉弹窗即可直接点登录。

## 风险

- 首次使用必须填一次地址，比原先“有默认值可直接试”多一步；这是需求要的显式化。
- `index.html` 与 `export-test-case.js` 的 DOM id 必须一致（`midscene-auth-platform-url` / `midscene-auth-url-hint`），改一处必须同步另一处。
