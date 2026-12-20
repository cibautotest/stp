# 验证证据

## 环境

- Windows，工作目录 `c:\stp-tty`
- JDK: `C:\Program Files\Java\jdk-11.0.32`
- 日期：2026-12-19

## 1. 后端构建与单测

```
$ mvn -q -pl platform-service -am compile -DskipTests
exit 0

$ mvn -q -pl platform-service -am package -DskipTests
产出: backend/platform-service/target/platform-service-1.0.0-SNAPSHOT.jar (97,491,357 bytes, 2026-12-19 01:56)
```

Surefire 报告核对（均 `errors=0 failures=0`）：

| 测试类 | tests |
| --- | --- |
| ReportStepServiceTest（新增） | 4 |
| ReportCancelServiceTest（新增） | 4 |
| TestCaseLastReportServiceTest（新增） | 1 |
| ExecutionDispatcherTest | 17 |
| ExecutionReportServiceTest | 5 |
| CaseExecutionServiceTest | 19 |

备注：Maven 测试进程结束后沙箱报告 Program Blacklist 拦截 `WMIC.exe`（环境策略），不影响 surefire 用例结果；以上统计取自 `target/surefire-reports/TEST-*.xml`。

### 全量后端单测（打包前置）

```
$ mvn -q -pl platform-service -am test
surefire XML 汇总: TOTAL_TESTS=481 BAD_SUITES=0（0 failures / 0 errors）
```

首次全量运行发现 `CreateAndExecutePageDataTest` 2 项 NPE：`CreateAndExecuteService` 新增的 `ExecutionReportService` 依赖未在该测试类中 Mock；已补齐 `@Mock ExecutionReportService`，该类 3 项与全量 481 项均通过。

## 2. 执行引擎构建与单测

```
$ cd execute-service
$ npx tsc --noEmit        # exit 0
$ npm run build           # tsc 成功，dist/ 更新（已清理历史遗留 dist/tests）
$ npx vitest run --exclude 'tests/logger.test.ts'
Test Files  21 passed (21)
Tests       174 passed (174)
$ npx vitest run test/step-execution.test.ts
Test Files  1 passed (1)
Tests       9 passed (9)
$ npx vitest run test/worker-placeholder.test.ts
Test Files  1 passed (1)
Tests       6 passed (6)
```

已知无关失败：`tests/logger.test.ts` 4 项失败（`pruneOldLogs is not a function`，`src/utils/logger.ts` 未导出该函数，本次未改动该文件）；全量并发时 `tests/form-fill.test.ts` 偶发超时，单独及排除 logger 后复跑 33/33 通过。

## 3. 前端类型检查、单测与构建

```
$ cd frontend
$ npm run type-check      # vue-tsc --noEmit，exit 0
$ npm test
Test Files  29 passed (29)
Tests       297 passed (297)
$ npx vite build --emptyOutDir false
✓ built in 29.43s
产出: frontend/dist/index.html 及 dist/assets/*
```

备注：`npm run build` 默认 `emptyOutDir` 在清空旧 `dist/` 时触发沙箱 safe-delete shim 超时；使用同版本 Vite 的 `--emptyOutDir false` 完成构建，旧产物已由 Vite 覆盖同名入口。用户可在本机终端直接执行 `npm run build` 获得干净产物。

## 4. 交互优化与执行日志移除（复验）

- 前端：`npm run type-check` 通过；`npm test` 27 文件 / 276 项通过（已删除 `executionLog.test.ts`、`useExecutionRunLog.test.ts` 共 21 项）；`npx vite build --emptyOutDir false` 构建通过。
- 后端：`mvn -q -pl platform-service,gateway-service -am package -DskipTests` 通过；`ReportStepServiceTest` 4、`ReportCancelServiceTest` 4、`ExecutionDispatcherTest` 17、`CreateAndExecutePageDataTest` 3 全部通过（`errors=0 failures=0`）；全量单测此前已确认 481 项通过。
- 执行引擎：`npx tsc --noEmit`、`npm run build` 通过；`step-execution.test.ts` 9 项、`worker-placeholder.test.ts` 6 项通过。

## 5. 未执行项

- 端到端/接口实测：按用户要求由用户自行执行，未启动平台/执行机/节点做真实浏览器执行验证。
