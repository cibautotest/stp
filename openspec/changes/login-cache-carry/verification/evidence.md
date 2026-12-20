# 验证证据：login-cache-carry

> 记录时间：2026-12-14。环境：Windows 本机；平台 `localhost:8081`（由 jar 启动）；执行引擎以 HTTP 模式运行在宿主机 `localhost:3001`；临时启动了一个本地登录页（`localhost:18082`，含用户名、密码输入框和登录按钮，登录后显示"登录成功，欢迎回来"）。脚本与输出保存在 `logs/verify/`（`login-cache-api.js`、`login-cache-api.out`）。

## 1. 编译与单元测试

| 检查项 | 命令 | 结果 |
|---|---|---|
| 平台后端编译与单测 | `cd backend; mvn -q -pl platform-service -am test` | 退出码 0。全量 372 条通过（含新增与改动的用例） |
| 引擎类型检查与构建 | `cd execute-service; npx tsc`、`npm run build` | 退出码均为 0 |
| 引擎单测 | `node node_modules/vitest/vitest.mjs run test/login-cache.test.ts test/worker-placeholder.test.ts test/job-runner.test.ts test/job-schema.test.ts` | 退出码 0，4 个文件 34 条通过（`login-cache.test.ts` 13 条） |
| 迁移脚本 | `V20261214.2__add_login_method_cache_content.sql` | 平台启动时由 Flyway 自动执行：`Migrating schema uitest to version "20261214.2 - add login method cache content"`，`Successfully applied 1 migration` |

新增的后端单测：

| 测试类 | 用例 |
|---|---|
| `InternalLoginCacheControllerTest` | 正常回传 200 并写入；token 错误 401 不写入；登录方式不存在 404；内容超限 413；ID 非法 400 |
| `LoginMethodServiceUpdateTest` | 修改密码后状态重置且用显式置空的更新语句清掉缓存内容；只改名称时缓存保持；创建与更新请求里的 `cacheContent` 被忽略；回传内容时用显式 `set cache_content` 的语句 |
| `CaseExecutionDefaultLoginTest` | 登录方式有缓存内容时执行请求带 `cacheContent`；没有时不带 |

引擎单测（`test/login-cache.test.ts`）：落盘（下发才写、未下发不动文件、分片不写、路径）；变化判定；回传（首次生成回传到 `/internal/login-caches/{id}` 且请求头带令牌、命中未变不回传、无文件不请求、分片跳过、接口不可用不抛出）；共享回传函数（地址拼接、缺文件不请求、失败只告警）。

单元测试过程中的一处调整：最初用 MyBatis-Plus 的 Lambda 更新包装器来清空缓存内容，在纯单元测试里无法解析列名（没有初始化表信息）。仓库里已有的同类写法（`EnvironmentService` 清空默认账户）用的是字符串列名的 `UpdateWrapper`，改成一致的写法后通过。

运行全量后端测试时出现过一次 `CaptchaServiceTest.verify_wrongCode` 失败（验证码大小写不敏感导致的随机偶发），重跑通过，与本次改动无关。

## 2. 接口实测

步骤：新建本地账号类型的登录方式（登录页为临时登录页）→ 新建一条绑定它的 NLP 用例 → 通过平台执行三次 → 修改登录方式密码 → 再执行一次。

| 检查项 | 结果 |
|---|---|
| 新建登录方式（A1 准备） | 201，`cacheStatus = uncached` |
| 第一次执行（A1） | 执行状态 `completed`；平台日志出现 `PUT /api/platform/internal/login-caches/{登录方式ID}`，响应 200；引擎日志"登录缓存已回传平台"；登录方式的 `cacheStatus` 变为 `cached` |
| 第二次执行（A2） | 执行状态 `completed`；引擎日志"已写入平台下发的登录缓存"（说明平台下发了非空的缓存内容）；本次没有回传请求（内容未变）；登录阶段耗时比第一次短 |
| 修改密码（A5） | `PUT /api/platform/login-methods/{id}` 返回 200，`cacheStatus = uncached` |
| 第三次执行 | 执行状态 `completed`；引擎日志没有"已写入平台下发的登录缓存"，说明平台保存的缓存内容已被清空；本次登录重新生成缓存并回传 |
| 列表不含缓存内容（A3） | 修正前：`GET /api/platform/login-methods?projectId=...` 的响应里有 `"cacheContent": null`。给实体字段加上"为空时不输出"的注解并重新打包平台后复测：响应的键为 `id, projectId, name, type, loginUrl, roleName, username, password, stepsNlp, yamlScript, cacheStatus, enabled, createdAt, updatedAt, deleted`，不再包含 `cacheContent` |
| 更新请求夹带缓存内容（A4） | 修改密码的请求体里带了 `cacheContent: "forged-content"`，随后第三次执行没有下发任何缓存，说明该字段被忽略 |
| 错误 token（A6） | `PUT /api/platform/internal/login-caches/{id}` 带错误令牌返回 401 |

实测完成后，为验证创建的用例与登录方式已通过接口删除。

## 3. 与设计的差异

| 项 | 说明 |
|---|---|
| 迁移脚本名 | 设计写的是 `V20261126`，实际为 `V20261214.2`（版本号必须大于仓库已有的最大版本 `20261213`） |
| 按环境分片的登录缓存 | 登录方式含占位符时，引擎按环境把登录缓存分成 `login_{id}__{cacheKey}` 多份，而平台只有一个 `cache_content` 字段，无法区分环境。本次只对不分片的登录方式（缓存 ID 为 `login_{id}`）下发与回传；分片的登录方式在纳管节点上每次都会重新登录。这一点设计里没有考虑到，需要后续决定是否为平台增加按环境保存的能力 |

## 4. 尚未验证

| 项 | 说明 |
|---|---|
| A7（平台不可用时回传失败不影响执行） | 只由单测覆盖，没有做端到端实测 |
| A8（分片登录方式） | 落盘与回传的跳过逻辑由单测覆盖，没有用真实的分片登录方式执行 |
| 纳管节点容器内的登录缓存 | 本次在宿主机上的 HTTP 模式引擎验证。容器内使用同一份引擎代码，等 `managed-node-scheduling` 能派发作业后再在容器里复测 |
