# 任务清单：plugin-login-platform-url

> 进度追踪唯一事实源：实施过程中实时勾选 [x]

## 1. 登录页结构

- [ ] 1.1 `index.html` 登录卡片新增「平台地址」输入框（`#midscene-auth-platform-url`，位于账号之上）与提示文案（`#midscene-auth-url-hint`）
- [ ] 1.2 补充提示样式，并适配暗色主题（`.dark` 分支）

## 2. 交互逻辑（`scripts/export-test-case.js`）

- [ ] 2.1 新增 `getStoredPlatformUrl` / `normalizePlatformUrl` / `savePlatformUrl`，统一地址读写与 `IP:端口 → http://IP:端口` 归一化
- [ ] 2.2 新增 `hydrateAuthPlatformUrl` / `syncAuthLoginButton`：回填地址、按有无地址切换登录按钮禁用态与提示
- [ ] 2.3 `handleLogin` 前置校验：地址为空拦截并聚焦，非空则保存后登录
- [ ] 2.4 `showAuthOverlay` 显示时回填；地址弹窗保存后同步；`tryRestoreAuth` 未配置地址时直接返回 false
- [ ] 2.5 绑定地址框 `input` / `blur` 事件与初始化回填

## 3. 验证

- [ ] 3.1 `node --check scripts/export-test-case.js` 语法通过
- [ ] 3.2 HTML 中新增 id 唯一、与 JS 引用一致
- [ ] 3.3 手工验收清单与证据写入 `verification/`（含清空地址、简写补全、首次登录三条主路径）
