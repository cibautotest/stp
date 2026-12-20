# 验收用例：login-cache-carry

> 单测代码位置：后端 `platform-service/src/test/java/com/smarttesting/platform/`（`service/LoginMethodServiceUpdateTest`、`service/CaseExecutionDefaultLoginTest`、`controller/InternalLoginCacheControllerTest`）；引擎 `execute-service/test/login-cache.test.ts`。

## 单元测试（red-green）

| 编号 | 用例 | 预期 | 覆盖点 |
|---|---|---|---|
| U1 | 修改登录方式密码后保存 | `cache_status = uncached` 且 `cache_content` 被置空 | `LoginMethodService.updateMethod` |
| U2 | 仅修改登录方式名称 | 状态与缓存内容均不变 | 同上 |
| U3 | 组装执行请求，登录方式有缓存 / 无缓存 | 负载带 / 不带 `cacheContent` | `CaseExecutionService.buildExecuteRequest` |
| U4 | 回传接口：正确凭证 / 错误凭证 / 登录方式不存在 / 内容超限 | 200 / 401 / 404 / 413 | `InternalLoginCacheController` |
| U5 | 回传判定：首次生成 / 命中未变 / 未下发且无文件 / 分片登录方式 / 回传接口不可用 | 回传 / 不回传 / 不请求 / 跳过 / 不向上抛出；"登录失败不调用"由代码结构保证（回传只在登录成功的分支里调用） | 引擎 `core/login-cache.ts` |
| U6 | 登录阶段开始时的落盘 | 下发则写入、未下发不创建文件、分片登录方式不写入 | 引擎 `core/login-cache.ts` |

## 接口与端到端验收

| 编号 | 步骤 | 预期 |
|---|---|---|
| A1 | 新建登录方式（本地账号类型）并执行一条引用它的用例 | 执行完成后库中 `cache_status = cached`、`cache_content` 非空 |
| A2 | 再次执行同一用例，查看引擎日志 | 下发请求带 `loginMethod.cacheContent`，登录阶段命中缓存 |
| A3 | 调用 `GET /api/platform/login-methods?projectId=...` | 响应不含 `cacheContent` 字段值 |
| A4 | `PUT /api/platform/login-methods/{id}` 请求体携带 `cacheContent` | 库中缓存内容不变 |
| A5 | 修改该登录方式的密码 | `cache_status = uncached`、`cache_content` 为空 |
| A6 | 用错误 token 调用 `PUT /api/platform/internal/login-caches/{id}` | 401，库中内容不变 |
| A7 | 停掉平台后触发一次带登录方式的执行（引擎回传失败） | 执行结果正常上报成功，引擎日志仅有回传告警（没有做端到端实测，由单测 U5 的"回传接口不可用"覆盖） |
| A8 | 使用含占位符、按环境分片缓存的登录方式执行 | 引擎不写入平台下发的缓存，也不回传（平台只保存单一内容）；日志提示跳过 |
