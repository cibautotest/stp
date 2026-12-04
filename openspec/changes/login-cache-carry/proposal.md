# Proposal: 登录缓存由平台下发并在执行后回传

## 背景 (Why)

登录缓存（`midscene_run/cache/login_{id}.cache.yaml`）目前只存在于执行机磁盘，平台只持有一个状态标记（`cache_status = uncached/cached`），对缓存内容一无所知。这带来两个问题：

- 平台纳管的执行节点是"一次执行一个全新容器"，容器销毁即缓存丢失，每条用例都要重新走大模型登录，"登录一次、全项目复用"失效；
- 自建执行机换一台机器缓存就没了，平台无法迁移。

用例缓存已经是"平台下发 + 执行后回传"的模式（`test_cases.cache_content` ↔ `ExecuteRequest.cacheContent` ↔ `PUT /internal/caches/{caseId}`），登录缓存照同样的模式补齐，两种执行方式就能共用一套缓存语义。

## 变更内容 (What Changes)

- `login_methods` 新增 `cache_content` 列，保存登录缓存内容。
- `ExecuteRequest.LoginMethodPayload` 新增 `cacheContent` 字段；平台下发执行时把登录缓存一并下发。
- 执行引擎在登录阶段开始前把下发的缓存写到 `midscene_run/cache/login_{id}.cache.yaml`；登录成功后，若缓存内容有变化则回传平台。
- 新增内部接口 `PUT /api/platform/internal/login-caches/{loginMethodId}`（`X-Report-Upload-Token` 校验），覆盖写入 `login_methods.cache_content`。
- 登录方式内容变更（`hasLoginContentChanged`）重置为 `uncached` 时，同时清空 `cache_content`。
- 登录方式的列表/创建/更新接口不返回、不接受 `cacheContent`，只能通过内部回传接口写入。
- 两种执行方式（自建、平台节点）行为一致，自建执行机升级引擎后同样生效。

不在范围：登录失败时自动作废缓存（现状是失败不回调，保持不变）；`cache-status` 接口补鉴权（历史遗留，另行处理）；Chrome 插件改造（插件走平台接口，不直接接触缓存）。

## Capabilities

### New Capabilities

- `login-cache-carry`：登录缓存内容由平台持有，执行时下发、执行后回传；登录方式内容变更时缓存内容随状态一起失效。

### Modified Capabilities

无（`openspec/specs/` 当前为空，既有能力规格散落在各变更目录下，本次不改动）。

## 影响

- **后端**：`LoginMethod` 实体、`LoginMethodService`、`LoginMethodController`、`ExecuteRequest.LoginMethodPayload`、`CaseExecutionService.buildExecuteRequest`、`CreateAndExecuteService`、新增 `InternalLoginCacheController`、`SecurityConfig` 白名单、迁移 SQL。
- **执行引擎**：`core/yaml-runner.ts`（`runLoginStage` 前落盘、成功后回传）、`core/worker.ts`（上传逻辑抽成共享函数）、`models/test-case.ts`、`queue/interface.ts`、`api/schemas.ts`、`api/openapi-schemas.ts`、`core/orchestrator.ts`（请求字段四层同步）。
- **接口**：新增 1 个免登录的内部回传端点（token 校验）；执行请求体新增可选字段，向后兼容。
- **数据**：1 个迁移（新增可空 LONGTEXT 列）。
