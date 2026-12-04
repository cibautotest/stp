# Tasks: execution-login-override

## 后端

- [x] 1. `ExecuteCaseRequest` 新增 `loginMethodId`（`@Size(max=64)`）；`ExecuteController.executeCase` 透传
- [x] 2. `CaseExecutionService.ExecutionOptions` 新增 `loginMethodId` 与三参构造、`of(environmentId, params, loginMethodId)`
- [x] 3. `buildExecuteRequest`：账户解析改为"本次临时指定 > 用例直绑 > 环境默认"；校验临时账户存在且同项目；日志加 `loginOverride=`
- [x] 4. 单测 `CaseExecutionDefaultLoginTest` +3：覆盖生效、空串不登录、未知/外项目账户被拒

## 前端

- [x] 5. `api/cases.ts`：`ExecuteOptions.loginMethodId`，请求体 `loginMethodId: options?.loginMethodId ?? undefined`
- [x] 6. `utils/loginAccount.ts`：`loginDecision`（纯函数）+ 单测 7 例
- [x] 7. `utils/loginAccount.ts`：`candidateAccounts`（纯函数，红 → 绿）+ 单测 4 例
- [x] 8. `ExecuteConfirmDialog.vue`：账户下拉、"后续都用这个账户"、不登录且无入口时拦截、payload 增加 `loginMethodId / rememberLogin`；"不登录"用哨兵值
- [x] 9. `views/detail/index.vue`：传入候选账户、用例直绑、环境默认、入口网址；`doExecute` 接 `loginDecision`，必要时写回绑定再执行

## 验证

- [x] 10. 后端编译 + 相关单测通过（3 个测试类 58 例；后端全量 238 例 0 失败）
- [x] 11. 前端 `vue-tsc --noEmit` 通过；改动文件 `read_lints` 零错误；前端全量单测 13 文件 184 例通过
- [x] 12. API 实测：拒绝外项目账户、拒绝未知账户、临时账户被接受、空串被接受、临时覆盖不改绑定
- [x] 13. 浏览器实测（真实后端 + 引擎）：换账户不记住 / 记住写回 / 再次打开默认值 / 不登录拦截 / 按环境登录类型筛选，15 项断言通过
- [x] 14. 引擎侧确认：临时账户触发了登录阶段，空串没有登录阶段
