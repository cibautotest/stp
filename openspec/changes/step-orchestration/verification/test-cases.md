# 验证用例清单：step-orchestration（Phase 1）

> 完成定义按 AGENTS.md：后端 mvn compile + 引擎 tsc + 前端改动文件零诊断 + 覆盖改动的基础单测通过；不要求 AI 端到端验证。

## 后端单元测试（JUnit5 + Mockito，Mock Mapper 不连库）

| 编号 | 覆盖点 | 代码位置（待补） |
|---|---|---|
| B1 | steps 派生 nlp：每步 descOf 拼接、空 steps 回退 | `TestCaseServiceStepsTest`（待建） |
| B2 | CaseContentDigest 计入 steps：steps 变更哈希变化 | `CaseContentDigestTest`（待补） |
| B3 | computeVariableRefs 扫描 steps 递归 params | `TestCaseServiceStepsTest` |
| B4 | opType 映射：select/datePicker/check→aiAct，提取→aiQuery 等 | `StepOpTypeMapperTest`（待建） |

## 执行引擎单元测试（Vitest）

| 编号 | 覆盖点 | 代码位置（待补） |
|---|---|---|
| E1 | opType 分发：默认 aiAct、精确动作/断言/提取/导航映射 | `tests/steps-dispatch.test.ts`（待建） |
| E2 | 无 steps 回退按行 aiAct（存量兼容） | `tests/steps-dispatch.test.ts` |
| E3 | steps 字段四层同步 + schema 接受 steps | `tests/steps-sync.test.ts`（待建） |
| E4 | defaultCacheable：提取类/datePicker false，其余 true | `tests/steps-dispatch.test.ts` |

## 前端单元测试（Vitest）

| 编号 | 覆盖点 | 代码位置（待补） |
|---|---|---|
| F1 | stepsToNlp/nlpToSteps 往返、descOf 各类型 | `utils/steps.test.ts`（待建） |
| F2 | defaultCacheable/isExtractType | `utils/steps.test.ts` |
| F3 | 变量扫描递归 params | `utils/steps.test.ts` |

## 构建验证

| 编号 | 命令 | 预期 |
|---|---|---|
| V1 | `cd backend; $env:JAVA_HOME="D:\jdk-11"; mvn -q -pl platform-service -am compile -DskipTests` | 退出码 0 |
| V2 | `cd execute-service; npx tsc` | 退出码 0 |
| V3 | 前端改动文件 read_lints | 零错误 |
| V4 | 各层 vitest/JUnit 新增单测 | 通过 |