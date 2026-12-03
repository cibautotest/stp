# Proposal: 插件登录反馈与清除范围修正

## 背景 (Why)

承接 `plugin-login-platform-url`（登录页新增平台地址框、未配置地址时禁用登录按钮）。上线后实测暴露三个体验问题：

1. **误报"用户名密码错误"**：`auth.js` 对任何非 2xx 响应都兜底成"用户名或密码错误"，地址填错（网关 HTML 错误页、404、5xx）时也报密码错，用户无法定位真实原因。
2. **登录按钮点击无反馈**：地址为空时按钮 `disabled`，点下去毫无反应；请求进行中也只有灰色禁用，没有"登录中"提示；若 `MidsceneAuth` 未加载，异常会让按钮永久停留在禁用态。
3. **清除按钮语义不清**：确认弹窗写"清空插件的全部本地历史数据"，用户担心（并误以为）会清掉登录态与平台地址。

## 变更内容 (What Changes)

- `scripts/auth.js`：登录错误分类——401 单独识别、非 JSON 响应按"平台响应异常（HTTP xxx）+ 当前地址"提示、12 秒超时、网络不可达提示带地址；返回体增加 `status` / `platformUrl`。
- `scripts/export-test-case.js`：
  - `normalizePlatformUrl` 去掉尾部斜杠，避免拼出 `//api/...` 被判 404。
  - `syncAuthLoginButton` 不再因地址为空禁用按钮（仅登录请求中禁用），地址为空点击后给出明确提示并聚焦地址框。
  - `handleLogin` 增加 `_loginBusy` 防重入、按钮"登录中..." loading 态、`try/finally` 保证按钮恢复、`MidsceneAuth` 缺失兜底、错误统一由 `setLoginError` 渲染；网络类错误仍自动弹出地址配置弹窗。
  - `handleClearHistory` 仅清「步骤日志 + 已生成用例指纹」，注释与确认文案明确"登录信息、平台地址、项目选择均保留"，不调用 `localStorage.clear()`。
- `index.html`：登录错误默认文案、地址提示文案、清空按钮 title。

## 影响

- **插件**：`scripts/auth.js`、`scripts/export-test-case.js`、`index.html`。
- **后端 / 执行引擎 / 平台前端**：无改动。
- **兼容性**：localStorage 键名与地址存储位置不变，老用户无感；不再因地址为空禁用按钮，改为点击拦截提示。
