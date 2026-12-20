# Design: 登录缓存由平台下发并在执行后回传

## Context

动机见 `proposal.md`。与本设计相关的现状：

- 用例缓存已是"库字段 ↔ 请求字段 ↔ 引擎落盘 ↔ Worker 收尾回传"的闭环：`test_cases.cache_content` → `ExecuteRequest.cacheContent` → `yaml-runner.ts` 开头 `writeFile` → `worker.ts` `uploadCacheIfPresent` → `InternalCacheController` `PUT /internal/caches/{caseId}`（token、大小、ID 校验后 `updateById`）。
- 登录缓存只有状态没有内容：`login_methods.cache_status` 由引擎 `PUT /login-methods/{id}/cache-status` 驱动，缓存文件 `midscene_run/cache/login_{id}.cache.yaml` 的读写全部由 Midscene 按 `cache.id` 隐式完成，引擎代码里没有显式 I/O。
- `LoginMethodController` 的列表、创建、更新接口直接收发 `LoginMethod` 实体（密码目前也是明文收发）。
- `SecurityConfig` 的免登录路径是逐条 `antMatchers(...).permitAll()`，不是 `/internal/**` 整体放行。

## Goals / Non-Goals

**Goals:**

- 登录缓存内容与用例缓存走同一套模式，自建执行机与平台节点行为一致。
- 引擎升级与平台升级谁先谁后都能工作。

**Non-Goals:**

- 登录失败时作废缓存；`cache-status` 接口补鉴权；密码加密；登录缓存命中率的可视化。

## Decisions

### D1 缓存内容存为 `login_methods.cache_content` 单列

与 `test_cases.cache_content` 同构（`LONGTEXT NULL`），不另建表。
备选：独立缓存表 —— 仓库里并不存在这样的表（用例缓存也是单列），另建反而多一层查询。

### D2 落盘点放在 `runLoginStage` 开头

`runLoginStage` 是三种执行模式（NLP、YAML、CODE）登录阶段的唯一入口，在这里落盘一处覆盖全部。
备选：在 `Worker.execute` 里落盘 —— Worker 拿不到"登录阶段是否已创建 Agent"的时机，且三处 runner 调用登录阶段的方式略有差异。

### D3 回传放在登录成功之后，且只在内容变化时回传

```
登录阶段成功
  ├─ 磁盘内容 === 下发内容（或都为空） → 不回传
  └─ 否则 → 异步 PUT /internal/login-caches/{loginMethodId}（失败仅告警）
```

理由：登录失败时 Midscene 可能留下半成品缓存，回传会把坏缓存固化到平台。现有 `reportLoginCacheStatus('cached')` 也在同一位置，两者并列。
备选：Worker 收尾统一回传（与用例缓存对齐）—— 用例缓存是"失败也回传"，对登录缓存不合适，见上。

### D4 新增独立的回传端点，不复用 `internal/caches/{caseId}`

现有端点按 `caseId` 查 `test_cases`，登录方式 ID 查不到会 404。新端点 `PUT /api/platform/internal/login-caches/{loginMethodId}` 照抄其校验顺序（ID 正则 → token → 大小 → 存在性），落库到 `login_methods.cache_content`。
路径变量直接用登录方式 ID（不带 `login_` 前缀），由引擎拼接文件名。

### D5 内容变更时用显式置空清除缓存

MyBatis-Plus 的 `updateById` 跳过 null 字段，直接 `setCacheContent(null)` 清不掉库里的值。`updateMethod` 在 `hasLoginContentChanged` 为真时，用 `LambdaUpdateWrapper` 显式 `set(cache_content, null)`，与 `cache_status = uncached` 在同一次更新里完成。

### D6 业务接口隔离 `cacheContent`

- 列表、创建、更新的响应：返回前 `setCacheContent(null)`。
- `updateMethod` 入口：强制 `method.setCacheContent(null)`，客户端传值一律忽略。
- 创建接口同理忽略。

### D7 大小上限与用例缓存一致

`LoginMethodPayload.cacheContent` 标 `@Size(max = 500000)`，与 `ExecuteRequest.cacheContent` 相同；内部端点沿用 `reports.max-upload-size`。

### D8 上传代码抽成共享函数

`worker.ts` 里 `uploadCacheIfPresent` 的"读文件 + PUT + token + 仅告警"逻辑抽为共享函数（接收 URL 后缀与缓存 ID），用例缓存与登录缓存共用，避免再复制一份。

## Risks / Trade-offs

- [并发执行同一登录方式时多处回传，后写覆盖] → 单次回传是整文件覆盖，缓存内容互不依赖历史版本，后写覆盖可接受；与用例缓存现状一致。
- [自建执行机磁盘上已有旧登录缓存，平台最初没有] → 未下发时引擎不动磁盘文件，旧缓存照常生效；首次登录成功后回传，平台即获得内容，自然收敛。
- [`cache-status` 接口无鉴权（现状）] → 本次不处理，记入 proposal 的不在范围。
- [回传先于 `cache-status` 的时序] → 两者互不依赖：状态只用于展示，派发时只看内容是否为空。
- [登录方式含占位符时，引擎按环境把登录缓存分成 `login_{id}__{cacheKey}` 多份] → 实施时发现，设计未覆盖。平台只有一个 `cache_content` 字段，无法区分环境，因此只对不分片的登录方式下发与回传；分片的登录方式在纳管节点上每次都会重新登录。是否为平台增加按环境保存的能力，待后续决定。

## Migration Plan

1. 执行迁移 `V20261214.2__add_login_method_cache_content.sql`（新增可空列，平台启动时由 Flyway 自动执行）。
2. 部署平台。此时引擎尚未升级，行为与现状一致。
3. 升级引擎（自建执行机需自行更新）。首次执行带登录方式的用例后，`login_methods.cache_content` 出现内容。
4. 回滚：平台回滚后引擎的回传请求得到 404，仅告警；引擎回滚后不再读取与回传该字段。两侧均可独立回滚。

## 单测落点

- 引擎 Vitest：登录缓存路径拼接、`shouldUploadLoginCache(下发内容, 磁盘内容)` 的判定（相同 / 不同 / 未下发 / 登录失败不调用）。
- 后端 JUnit + Mockito：`LoginMethodService.updateMethod` 在内容变更时清空缓存、未变更时保留；`InternalLoginCacheController` 的 401 / 404 / 413 / 200 分支。
