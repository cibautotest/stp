# 验收用例：本地执行机不可达时自动回退平台节点

| 编号 | 场景 | 步骤 | 预期 |
|---|---|---|---|
| U1 | 本地连接失败且平台就绪 | 单测 `ExecutionDispatcherTest.localUnreachableFallsBackToPlatform`：LOCAL 路由，`asyncExecute` 抛 `ResourceAccessException(ConnectException)`，平台有镜像与模型 | 返回 32 位平台 executionId；`effectiveRoute=PLATFORM`；写 QUEUED 作业（镜像、sealed=1）与 PENDING 账本（jobId 非空、executeServiceUrl 空） |
| U2 | 本地未配置地址且平台就绪 | 单测 `localMissingUrlFallsBackToPlatform`：resolver 抛“未配置执行机” | 自动走平台节点入队，不调用本地执行机 |
| U3 | 本地连不上且平台未就绪 | 单测 `localUnreachableWithoutPlatformReadyRethrowsOriginalError`：无镜像 | 抛原始 `ResourceAccessException`；不写作业项/账本 |
| U4 | 本地可达但返回 HTTP 500 | 单测 `localHttpErrorDoesNotFallback` | 原样抛出 `HttpServerErrorException`，不查平台镜像、不建平台作业 |
| U5 | 批次已有本地占位作业 | 单测 `localFallbackPromotesLocalBatchPlaceholder`：`engine_version` 为空的占位作业存在 | 原地升级：写入当前镜像、`status=QUEUED`、`sealed=0`、itemCount=1、maxRuntimeSec=1200；不新建作业；写 PENDING 账本指向同一 jobId |
| U6 | 批次无占位作业 | 单测 `localFallbackCreatesPlatformBatchJob` | 新建平台批次作业（engineVersion 为当前镜像、sealed=0、expectedTotal 保留），不调用本地 |
| U7 | 占位升级服务方法 | 单测 `JobQueueServiceTest.promotesLocalBatchPlaceholder` | 写入镜像、状态 QUEUED、sealed=0，调用 `updateById` |
| U8 | 提交前校验兜底 | 单测 `localRouteRequiresEngineOrPlatformFallback` | 本地无地址 + 平台就绪 → 通过；平台未就绪 → 错误同时包含“未配置执行机”和“尚未配置执行引擎镜像” |
| U9 | 原有判定/派发回归 | `ExecutionDispatcherTest` 原有 12 条判定与派发用例、其余后端全量单测 | 全部通过 |

API 验证（A1）：临时实例 18081 上，将 sysadmin 个人执行机地址临时设为 `http://127.0.0.1:39999`（不可达）、项目执行方式临时设为 `LOCAL`，调用 `POST /api/platform/execute/cases/2090666783431925762`；验证后恢复临时配置并清理数据。

单测代码位置：

- `backend/platform-service/src/test/java/com/smarttesting/platform/service/ExecutionDispatcherTest.java`
- `backend/platform-service/src/test/java/com/smarttesting/platform/service/JobQueueServiceTest.java`
