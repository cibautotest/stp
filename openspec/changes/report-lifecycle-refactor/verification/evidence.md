# 验证证据

## 后端

- `mvn -q -pl platform-service -am compile -DskipTests`：退出码 0
- `mvn -pl platform-service test`：`Tests run: 462, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`
- `mvn -q -pl platform-service -am package -DskipTests`：退出码 0

## 执行引擎

- `npx tsc --noEmit`：退出码 0
- `npm run build`：退出码 0
- `npx vitest run test/report-id.test.ts test/job-schema.test.ts test/job-runner.test.ts test/orchestrator-report-name.test.ts`：4 files / 19 tests passed
- 说明：全量 `npm test` 存在与本次改动无关的既有失败（`tests/logger.test.ts` 的 `pruneOldLogs` 导出问题、`dist/tests/placeholder.test.ts` 旧编译产物），未在本变更中处理。

## 前端

- `npm run type-check`（vue-tsc）：退出码 0
- `npm test`：28 files / 291 tests passed
- `npx vite build --outDir .build-check`：退出码 0（`npm run build` 在当前沙箱清理 `dist` 时触发环境 safe-delete 超时，改用独立输出目录验证构建产物）
