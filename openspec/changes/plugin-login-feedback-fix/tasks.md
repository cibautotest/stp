# 任务清单：plugin-login-feedback-fix

> 进度追踪唯一事实源：实施过程中实时勾选 [x]

## 1. 登录错误分类（`scripts/auth.js`）

- [x] 1.1 `login()` 按 `Content-Type` 判断 JSON；401 单独识别并提示账号归属地址
- [x] 1.2 非 2xx 且无 JSON 体 → 「平台响应异常（HTTP xxx）+ 地址」；2xx 无 token → 「不是 STP 平台服务」
- [x] 1.3 12 秒 `AbortController` 超时；网络不可达/超时提示均带当前地址；返回体增加 `status` / `platformUrl`

## 2. 登录交互反馈（`scripts/export-test-case.js`）

- [x] 2.1 `normalizePlatformUrl` 去尾部斜杠
- [x] 2.2 `syncAuthLoginButton` 仅在 `_loginBusy` 时禁用按钮，地址为空改为点击拦截提示
- [x] 2.3 `handleLogin` 增加 `_loginBusy` 防重入 + 「登录中...」loading + `try/finally` 恢复按钮
- [x] 2.4 `MidsceneAuth` 缺失/内部异常兜底提示，不再让按钮卡死禁用态
- [x] 2.5 新增 `setLoginError`，成功清空错误；网络类错误触发地址配置弹窗

## 3. 清除范围收敛

- [x] 3.1 `handleClearHistory` 只清 `midscene_step_log` + `midscene_exported_steps`，注释声明不得触碰登录态/地址/项目
- [x] 3.2 确认文案与按钮 title 明示「登录信息、平台地址、项目选择均保留」

## 4. 文案（`index.html`）

- [x] 4.1 登录错误默认文案改为「登录失败，请重试」
- [x] 4.2 地址提示改为「请填写平台服务地址（如 http://10.3.71.237:8081），否则无法登录」

## 5. 验证

- [x] 5.1 `node --check` 两个脚本语法通过
- [x] 5.2 桩测试 `login()` 六种响应分支，输出符合预期（见 `verification/evidence.md`）
- [x] 5.3 `read_lints` 零诊断；HTML id 与 JS 选择器一致
- [ ] 5.4 浏览器手工验收三条主路径（见 `verification/test-cases.md`）
