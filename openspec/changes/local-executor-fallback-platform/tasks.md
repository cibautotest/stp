# Tasks: 本地执行机不可达时自动回退平台节点

- [x] 1. `ExecutionDispatcher`：本地未配置执行机地址或连接失败（`ResourceAccessException`/`IOException` 原因链）时自动回退 `dispatchToPlatform`；平台未就绪保留原始错误、HTTP 错误不回退
- [x] 2. `ExecuteServiceGateway`：RestTemplate 连接超时 3s、读取超时 30s
- [x] 3. 批次场景：本地占位作业创建时机后移到本地提交成功之后；`JobQueueService.promoteLocalBatchJob` 将已有本地占位作业原地升级为平台批次作业
- [x] 4. `assertExecutable` 本地地址缺失时改为校验平台节点兜底就绪；两边都不可用返回合并原因
- [x] 5. `DispatchCommand.effectiveRoute` + `DebugExecutionService` 按实际生效链路处理本地地址缓存
- [x] 6. 补充单测：`ExecutionDispatcherTest`（回退成功、未配置地址回退、平台未就绪抛原错、HTTP 5xx 不回退、批次占位升级、批次新建、预校验）、`JobQueueServiceTest`（占位升级）
- [x] 7. 后端编译 + 全量单测通过
- [x] 8. API 实测（临时实例验证本地不可达自动生成平台 PENDING 账本与 QUEUED 作业）
- [x] 9. 补齐 verification 证据与报告
