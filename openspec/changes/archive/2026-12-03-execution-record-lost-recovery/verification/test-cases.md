# 验收用例清单

## 单元测试

### 引擎：状态查询错误码语义

代码：`execute-service/test/status-error-status.test.ts`（Vitest）

| # | 用例 | 输入 | 预期 |
|---|---|---|---|
| E1 | 记录不存在 | `NotFoundError('执行记录不存在: abc')` | 状态码 404 |
| E2 | 参数校验失败 | `ValidationError('bad')` | 状态码 400 |
| E3 | 引擎内部错误 | `ExecutionError('boom')` / `new Error('unexpected')` | 状态码 500（不得伪装成 404） |

### 平台：定时同步收敛

代码：`backend/platform-service/src/test/java/com/smarttesting/platform/service/ExecutionStatusSyncServiceTest.java`

| # | 用例 | 输入 | 预期 |
|---|---|---|---|
| P1 | 执行机 404（记录已丢失） | `selectRunningRecords` 返回 1 条 RUNNING；`getStatus` 抛 `HttpClientErrorException(404)`；用例存在 | 执行记录 `FAILED`；用例 `FAILED`；`upsertSingleReport(..., executionId)` 收到 `FAILED` 报告且 error 含「执行记录丢失」；方法不抛异常 |
| P2 | 执行机 5xx（可重试） | 同上，`getStatus` 抛 `HttpServerErrorException(500)` | 不调用 `updateById`，无报告写入，方法不抛异常 |

## 编译/静态检查

| # | 命令 | 预期 |
|---|---|---|
| C1 | `mvn -q -pl platform-service -am compile -DskipTests` | 退出码 0 |
| C2 | `cd execute-service; npx tsc --noEmit` | 退出码 0 |
| C3 | 新增 SQL 首字节非 `EF BB BF` | 无 BOM |

## 端到端（部署后人工确认）

| # | 步骤 | 预期 |
|---|---|---|
| V1 | 重启 execute-service 后查看平台日志 | 出现一次 `Execution lost on engine, marking FAILED` 后不再重复报错 |
| V2 | 用例列表刷新 | 原本「执行中」的用例变为「失败」，报告中心出现对应失败报告 |
| V3 | 执行一条新用例 | 正常完成，状态流转不受影响 |
