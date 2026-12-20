# 验证证据：case-execution-config

## 后端

- 定向单测：
  - `CaseExecutionConfigTest`: Tests run: 4, Failures: 0, Errors: 0
  - `ExecutionDispatcherTest`: Tests run: 15, Failures: 0, Errors: 0
  - `CaseExecutionConfigExecutionTest`: Tests run: 3, Failures: 0, Errors: 0
  - `CaseExecutionServiceTest`: Tests run: 19, Failures: 0, Errors: 0
  - `CaseExecutionParameterTest`: Tests run: 12, Failures: 0, Errors: 0
  - `CaseExecutionDefaultLoginTest`: Tests run: 10, Failures: 0, Errors: 0
- 全量单测：`mvn -q -pl platform-service -am test -DfailIfNoTests=false` → 退出码 0

## 前端

- 定向单测：`npx vitest run src/utils/caseExecutionConfig.test.ts src/utils/executionOptions.test.ts` → 2 files / 12 tests passed
- 全量单测：`npm test` → 27 files / 287 tests passed，退出码 0
- 类型检查：`npm run type-check` → 退出码 0
- 诊断：改动文件 `ReadLints` → No diagnostics found

## 迁移脚本

- 新增 `backend/platform-service/src/main/resources/sql/V20261217__add_case_execution_config.sql`（UTF-8 无 BOM，版本号 > 20261215）
