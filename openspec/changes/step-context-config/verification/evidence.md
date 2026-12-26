# 验证证据：step-context-config

日期：2026-12-21

## 1. 后端编译与全量单测

命令（JDK 11：`C:\Program Files\Java\jdk-11.0.32`）：

```powershell
cd C:\stp-tty\backend
mvn -q -pl platform-service -am compile -DskipTests
mvn -q -pl platform-service -am test
```

结果：
- compile exit code 0
- surefire 汇总：`tests=515 failures=0 errors=0 skipped=0 files=67`
- 新增测试报告：
  - `com.smarttesting.platform.util.StepContextsTest`：Tests run 10, Failures 0, Errors 0
  - `com.smarttesting.platform.service.NlpStandardizationStepContextsTest`：Tests run 3, Failures 0, Errors 0
  - `com.smarttesting.platform.service.YamlGeneratorStepContextTest`：Tests run 2, Failures 0, Errors 0
  - `com.smarttesting.platform.controller.TestCaseControllerStepContextsTest`：Tests run 8, Failures 0, Errors 0

注：Maven 执行期间沙箱提示 `WMIC.exe` 被安全策略拦截（与构建产物无关，上述报告已由 surefire 生成并核对）。

## 2. 执行引擎

```powershell
cd C:\stp-tty\execute-service
npx tsc --noEmit
npx vitest run tests/step-contexts.test.ts
npx vitest run
npm run build
```

结果：
- `tsc --noEmit` exit 0
- `tests/step-contexts.test.ts`：8 passed
- 全量 vitest：Test Files 1 failed | 22 passed；Tests 4 failed | 182 passed
  - 失败全部位于既有 `tests/logger.test.ts`（`DailyLogStream is not a constructor`、`pruneOldLogs is not a function`），`src/utils/logger.ts` 为 pino 实现且本次未改动该文件，属预存失效测试，与 step context 无关
- `npm run build`（tsc）exit 0

## 3. 前端

```powershell
cd C:\stp-tty\frontend
npx vitest run
npm run build
```

结果：
- 全量 vitest：30 files / 311 tests passed（其中 `src/utils/stepContexts.test.ts` 18 passed）
- `npm run build` = `vue-tsc --noEmit && vite build` exit 0（`dist` 已更新）
- 对本次改动的 12 个前端文件调用 IDE 诊断：`No diagnostics found`

## 4. 未实测项与原因

- 本机 8081/8080/8761/3306 端口由正在运行的容器/WSL 环境占用（进程为 `wslrelay`/`com.docker.backend`），3001 为已运行的旧 node 进程；为避免中断用户当前环境，未重启后端/引擎，也未在本地触发 Flyway 迁移（规则禁止手工执行 DDL）。
- 因此真实 HTTP API 冒烟与端到端执行（`verification/test-cases.md` A1–A6）标注为待部署后验证。
