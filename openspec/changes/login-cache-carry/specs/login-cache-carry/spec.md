## Purpose

让登录缓存内容由平台持有：执行时随请求下发到执行端，执行结束后回传平台。使登录缓存在"一次执行一个全新容器"的纳管节点上仍然可用，并与用例缓存保持同一套语义。

## ADDED Requirements

### Requirement: 平台在下发执行时携带登录缓存

平台在下发执行请求时，若用例引用了需要登录的登录方式（`type != none`）且该登录方式存有缓存内容，则 SHALL 把缓存内容放入 `ExecuteRequest.loginMethod.cacheContent` 一并下发。

#### Scenario: 登录方式已有缓存
- **WHEN** 用例引用的登录方式 `cache_status = cached` 且 `cache_content` 非空
- **THEN** 下发的执行请求中 `loginMethod.cacheContent` 等于该内容

#### Scenario: 登录方式尚无缓存
- **WHEN** 用例引用的登录方式 `cache_content` 为空
- **THEN** 下发的执行请求中不带 `loginMethod.cacheContent`

#### Scenario: 免登录
- **WHEN** 用例未引用登录方式或登录方式 `type = none`
- **THEN** 平台不读取也不下发登录缓存

### Requirement: 引擎在登录阶段前落盘登录缓存

执行引擎 SHALL 在创建登录阶段 Agent 之前，把下发的 `loginMethod.cacheContent` 写入 `midscene_run/cache/login_{loginMethodId}.cache.yaml`；未下发时 SHALL NOT 改动该文件。

#### Scenario: 下发了缓存
- **WHEN** 执行请求带 `loginMethod.cacheContent`
- **THEN** 登录阶段 Agent 被创建时，磁盘上的 `login_{id}.cache.yaml` 内容与下发内容一致

#### Scenario: 未下发缓存
- **WHEN** 执行请求不带 `loginMethod.cacheContent`
- **THEN** 引擎不创建也不覆盖该文件

### Requirement: 登录成功后回传发生变化的缓存

登录阶段成功后，若磁盘上的登录缓存内容与下发内容不同（含未下发的情况），引擎 SHALL 把内容 `PUT` 到 `/api/platform/internal/login-caches/{loginMethodId}` 并携带 `X-Report-Upload-Token`；内容相同或登录失败时 SHALL NOT 回传。回传失败 SHALL NOT 影响该次执行的结果。

#### Scenario: 首次登录生成缓存
- **WHEN** 未下发缓存且登录阶段成功，磁盘上生成了登录缓存
- **THEN** 引擎回传该内容

#### Scenario: 命中缓存且内容未变
- **WHEN** 下发了缓存，登录阶段成功，磁盘内容与下发内容相同
- **THEN** 引擎不回传

#### Scenario: 登录失败
- **WHEN** 登录阶段失败
- **THEN** 引擎不回传登录缓存，按现有逻辑上报执行失败

#### Scenario: 回传接口不可用
- **WHEN** 回传请求失败
- **THEN** 仅记录告警日志，执行结果不受影响

### Requirement: 登录缓存回传接口

平台 SHALL 提供 `PUT /api/platform/internal/login-caches/{loginMethodId}`（`text/plain`），校验规则与用例缓存回传接口一致，成功时覆盖写入 `login_methods.cache_content`。

#### Scenario: 正常回传
- **WHEN** 携带正确 token、登录方式存在、内容未超限
- **THEN** 返回 `{"success": true}`，`cache_content` 被覆盖

#### Scenario: token 错误
- **WHEN** 请求头 token 与平台配置不一致
- **THEN** 返回 401，不写入

#### Scenario: 登录方式不存在
- **WHEN** 路径中的登录方式 ID 不存在
- **THEN** 返回 404

#### Scenario: 内容超限
- **WHEN** 请求体超过配置的上传上限
- **THEN** 返回 413

### Requirement: 登录方式内容变更使缓存内容失效

更新登录方式时若 `hasLoginContentChanged` 为真，平台 SHALL 在把 `cache_status` 重置为 `uncached` 的同时清空 `cache_content`。

#### Scenario: 修改密码
- **WHEN** 登录方式的密码被修改
- **THEN** `cache_status = uncached` 且 `cache_content` 为空

#### Scenario: 只改名称
- **WHEN** 仅修改登录方式名称
- **THEN** `cache_status` 与 `cache_content` 均保持不变

### Requirement: 缓存内容不通过业务接口暴露

登录方式的列表、创建、更新接口 SHALL NOT 返回 `cacheContent`；更新请求中携带的 `cacheContent` SHALL 被忽略。缓存内容只能通过内部回传接口写入。

#### Scenario: 查询列表
- **WHEN** 调用 `GET /api/platform/login-methods?projectId=...`
- **THEN** 响应中不含 `cacheContent`

#### Scenario: 试图通过更新接口写入
- **WHEN** `PUT /api/platform/login-methods/{id}` 的请求体带 `cacheContent`
- **THEN** 该字段被忽略，库中内容不变
