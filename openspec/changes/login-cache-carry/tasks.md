# 任务清单：login-cache-carry

> 进度追踪唯一事实源：实施过程中实时勾选 [x]

## 1. 后端：数据模型与接口

- [x] 1.1 新增迁移 `V20261214.2__add_login_method_cache_content.sql`（`login_methods` 加可空 `cache_content LONGTEXT`），确认文件无 BOM 并在本地库执行成功（由 Flyway 在平台启动时自动执行；版本号需大于仓库已有的最大版本 `20261213`，因此没有采用原计划的 `V20261126`）
- [x] 1.2 `LoginMethod` 实体新增 `cacheContent`，`cd backend; mvn -q -pl platform-service -am compile -DskipTests` 退出码 0
- [x] 1.3 `ExecuteRequest.LoginMethodPayload` 新增 `cacheContent`（`@Size(max=500000)`）；`CaseExecutionService.buildExecuteRequest` 与 `CreateAndExecuteService` 组装登录方式负载时填入；单测断言"已有缓存带内容、无缓存不带"（`CaseExecutionDefaultLoginTest`）
- [x] 1.4 `LoginMethodService.updateMethod`：`hasLoginContentChanged` 为真时显式置空 `cache_content`（按仓库既有写法，用字符串列名的 `UpdateWrapper`，与 `EnvironmentService` 清空默认账户一致）；先写失败用例（改密码后内容仍在）再修到通过
- [x] 1.5 业务接口隔离：登录方式列表、创建、更新的响应不含 `cacheContent`（实体字段加了"为空时不输出"的注解，接口实测响应中没有该字段），创建与更新忽略客户端传入的该字段；API 实测确认
- [x] 1.6 新增 `InternalLoginCacheController`（`PUT /api/platform/internal/login-caches/{loginMethodId}`，校验顺序：ID 正则 → token → 大小 → 存在性），`SecurityConfig` 加白名单；单测覆盖 200 / 401 / 404 / 413

## 2. 执行引擎

- [x] 2.1 请求字段四层同步：`models/test-case.ts` 的 `LoginMethodPayload.cacheContent` → `api/schemas.ts` → `api/openapi-schemas.ts` → `queue/interface.ts`（类型随 `LoginMethodPayload` 传递）→ `core/execution-record.ts` 的任务映射（编排器的两处入队都用它）→ `core/worker.ts`；`cd execute-service; npx tsc` 退出码 0
- [x] 2.2 把 `worker.ts` 的 `uploadCacheIfPresent` 抽成共享的上传函数（`core/cache-upload.ts`），用例缓存改用它；Vitest 覆盖 URL 拼接与"失败只告警不抛出"
- [x] 2.3 `runLoginStage` 开头按下发内容写 `midscene_run/cache/login_{id}.cache.yaml`，未下发时不动文件；Vitest（临时目录）覆盖写入与不写两种情况
- [x] 2.4 登录成功后仅在磁盘内容与下发内容不同时回传；Vitest 覆盖"首次生成 / 命中未变 / 未下发且无文件 / 分片跳过"；"登录失败不调用"由代码结构保证（回传只在登录成功的分支里调用），没有单独的自动化用例；`npx vitest run` 中本次新增用例全部通过

## 3. 验证与交付

- [x] 3.1 后端 `mvn compile`、引擎 `npx tsc` 与 `npm run build` 退出码均为 0，记录到 `verification/evidence.md`
- [x] 3.2 API 实测：新建登录方式 → 执行带该登录方式的用例 → `cache_status = cached` 且缓存内容非空（下一次执行时引擎写入了平台下发的缓存）→ 再次执行时引擎日志显示下发了缓存；证据写入 `verification/evidence.md`
- [x] 3.3 API 实测：修改该登录方式密码后 `cache_status = uncached`，再次执行时引擎不再收到缓存；`GET /login-methods` 响应不含 `cacheContent`
- [x] 3.4 按 `verification/test-cases.md` 跑完全部验收用例，结论写入 `verification/report.md`
