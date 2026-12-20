# 验证证据

- 后端单测：`mvn -q -pl platform-service -Dtest=CaseExecutionConfigExecutionTest test` 通过（含新增计划配置覆盖/无配置沿用用例配置用例）。
- 后端全量测试：`mvn -pl platform-service test` → `Tests run: 469, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。
- 后端打包：`mvn -q -pl platform-service -am package -DskipTests` 退出码 0。
- 执行引擎：`npx tsc --noEmit`、`npm run build` 通过；`test/report-id.test.ts`、`test/job-runner.test.ts`、`test/job-schema.test.ts` 共 19 个测试通过。
- 前端：`npm run type-check` 通过；`npm test` 28 files / 293 tests 通过；`npx vite build --outDir .build-check` 构建成功。
- 端到端验收未执行（按用户要求）。
