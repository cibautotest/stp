# 验收用例：login-cache-carry

> 单测代码位置：后端 `platform-service/src/test/java/com/smarttesting/platform/service/`（`LoginMethodServiceTest`、`InternalLoginCacheControllerTest`）；引擎 `execute-service/tests/`（`login-cache.test.ts`）。

## 单元测试（red-green）

| 编号 | 用例 | 预期 | 覆盖点 |
|---|---|---|---|
| U1 | 修改登录方式密码后保存 | `cache_status = uncached` 且 `cache_content` 被置空 | `LoginMethodService.updateMethod` |
| U2 | 仅修改登录方式名称 | 状态与缓存内容均不变 | 同上 |
| U3 | 组装执行请求，登录方式有缓存 / 无缓存 | 负载带 / 不带 `cacheContent` | `CaseExecutionService.buildExecuteRequest` |
| U4 | 回传接口：正确凭证 / 错误凭证 / 登录方式不存在 / 内容超限 | 200 / 401 / 404 / 413 | `InternalLoginCacheController` |
| U5 | `shouldUploadLoginCache`：首次生成 / 命中未变 / 未下发且无文件 / 登录失败 | 回传 / 不回传 / 不回传 / 不调用 | 引擎 `yaml-runner.ts` |
| U6 | 登录阶段开始时的落盘 | 下发则写入、未下发不创建文件 | 引擎 `yaml-runner.ts` |

## 接口与端到端验收

| 编号 | 步骤 | 预期 |
|---|---|---|
| A1 | 新建登录方式（本地账号类型）并执行一条引用它的用例 | 执行完成后库中 `cache_status = cached`、`cache_content` 非空 |
| A2 | 再次执行同一用例，查看引擎日志 | 下发请求带 `loginMethod.cacheContent`，登录阶段命中缓存 |
| A3 | 调用 `GET /api/platform/login-methods?projectId=...` | 响应不含 `cacheContent` 字段值 |
| A4 | `PUT /api/platform/login-methods/{id}` 请求体携带 `cacheContent` | 库中缓存内容不变 |
| A5 | 修改该登录方式的密码 | `cache_status = uncached`、`cache_content` 为空 |
| A6 | 用错误 token 调用 `PUT /api/platform/internal/login-caches/{id}` | 401，库中内容不变 |
| A7 | 停掉平台后触发一次带登录方式的执行（引擎回传失败） | 执行结果正常上报成功，引擎日志仅有回传告警 |
