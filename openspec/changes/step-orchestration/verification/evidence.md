# 验证证据：step-orchestration（Phase 1）

> 完成定义按 AGENTS.md：编译 + tsc + 前端零诊断 + 基础单测；不要求 AI 端到端验证。

## 后端

- 编译：`cd backend; mvn -q -pl platform-service -am compile -DskipTests`（JDK 11.0.32）→ **EXIT=0**。
- 单测：`mvn -q -pl platform-service test -Dtest=StepsTest,CaseContentDigestTest` → **EXIT=0**（8 用例通过）。
  - StepsTest：派生 NLP（按类型模板）、空/非法 steps 兼容、opType 映射（select/datePicker/check→aiAct、query→aiQuery、ask→aiAsk、locate→aiLocate、reload→reload）、缓存默认（提取类/datePicker false）、载荷映射（显式 cacheable 优先）、变量扫描（递归 params，output 变量名不计入引用）。
  - CaseContentDigestTest：steps 变更哈希变化；nlp/yaml/steps 全同哈希稳定；null 与空串等价。
- 注：surefire 触发 WMIC.exe 被沙箱程序黑名单拦截（与代码无关，不影响构建/测试结果，EXIT=0）。

## 执行引擎

- 类型检查：`cd execute-service; npx tsc` → **EXIT=0**。
- 单测：`npx vitest run tests/steps-dispatch.test.ts` → **7/7 通过**。
  - resolveOpType（结构化意图→aiAct、显式 opType 优先）、renderSteps（params 渲染 intent/params）、dispatchStep（默认 aiAct + cacheable:false 注入、aiTap/aiInput 分发、aiQuery 返回值、sleep/gotoUrl 走 page）、isFileOp、buildStepPlan steps 标签。

## 前端

- 单测：`cd frontend; npx vitest run src/utils/steps.test.ts` → **8/8 通过**。
  - descOf 各类型、stepsToNlp/nlpToSteps 往返、parseSteps/serializeSteps、缓存默认/提取类、newStep 默认参数、变量扫描递归、类型注册表 op 映射。
- 诊断：ReadLints（steps.ts / StepsEditor.vue / create/index.vue / detail/index.vue / types/index.ts / api/cases.ts，severity=error）→ **无错误**。

## 改动文件清单

- 后端：`sql/V20261230__add_test_case_steps.sql`、`entity/TestCase.java`、`model/StepPayload.java`（新）、`util/Steps.java`（新）、`util/CaseContentDigest.java`、`service/TestCaseService.java`、`service/CaseExecutionService.java`、`controller/TestCaseController.java`、`model/ExecuteRequest.java`；测试 `util/StepsTest.java`（新）、`util/CaseContentDigestTest.java`（新）。
- 引擎：`models/test-case.ts`、`queue/interface.ts`、`core/execution-record.ts`、`core/worker.ts`、`core/yaml-runner.ts`、`core/step-plan.ts`、`core/steps-dispatch.ts`（新）、`api/schemas.ts`、`api/openapi-schemas.ts`；测试 `tests/steps-dispatch.test.ts`（新）。
- 前端：`utils/steps.ts`（新）、`utils/steps.test.ts`（新）、`components/steps/StepsEditor.vue`（新）、`types/index.ts`、`api/cases.ts`、`views/create/index.vue`、`views/detail/index.vue`。

## Phase 2 验证（步骤组资产库 + ref/group 展开）

- 后端编译：`mvn -q -pl platform-service -am compile -DskipTests` → **EXIT=0**。
- 后端单测：`StepExpanderTest,StepGroupSignatureTest,StepsTest,CaseContentDigestTest` → **EXIT=0**。
  - StepExpanderTest（6）：平铺原样、group 内联（id 命名空间+source.group）、ref 内联+${arg.P} 实参绑定+source.asset/version、循环引用检测、深度>5 抛错、资产缺失抛错。
  - StepGroupSignatureTest（3）：必填无默认入参提取、递归 ref 资产 ID 收集、指定资产实参绑定提取。
- 前端单测：`steps.test.ts` → **11/11**（含 group/ref 注册分组、descOf、newStep(group) 初始化子步）。
- 前端诊断：ReadLints（StepsEditor.vue / step-groups/index.vue / api/step-groups.ts / utils/steps.ts / router/index.ts / sidebarGroups.ts / create / detail，error）→ **零错误**。
- Phase 2 改动文件：后端 `sql/V20261231__add_step_groups.sql`、`entity/StepGroup.java`+`StepGroupVersion.java`、`mapper/StepGroupMapper.java`+`StepGroupVersionMapper.java`、`service/StepGroupService.java`+`StepExpander.java`+`CaseContentHasher.java`、`controller/StepGroupController.java`、`util/Steps.java`（增引用扫描）、`util/CaseContentDigest.java`（展开重载）、`service/TestCaseService.java`（@Lazy 展开扫描）、`CaseExecutionService/CreateAndExecuteService/ExecutionService/InternalScriptController`（哈希调用点）；测试 `StepExpanderTest.java`+`StepGroupSignatureTest.java`。前端 `api/step-groups.ts`、`views/step-groups/index.vue`、`components/steps/StepsEditor.vue`（group/ref）、`utils/steps.ts`（group/ref）、`router/index.ts`、`utils/sidebarGroups.ts`、create/detail 传 projectId。

## 未验证项（由用户自行执行）

- 端到端联调（创建 steps 用例 → 执行 → 引擎 opType 分发 → 报告/缓存回写）未做 API 实测（按 AGENTS.md 不要求 AI 端到端）。
- 详情页执行配置/变量/登录/缓存等既有功能与 StepsEditor 共存的回归未做端到端验证（诊断零错误，逻辑保留）。

## Phase 3/4 验证（runtime 作用域 + 迁移/AI 生成/插件）

- 后端编译：`mvn -q -pl platform-service -am compile -DskipTests` → **EXIT=0**。
- 后端单测：`StepsTest,StepExpanderTest,StepGroupSignatureTest,CaseContentDigestTest` → **EXIT=0**。
  - StepsTest 增 migrateFromNlp（每行→act 步、动态行不缓存、toJson/deriveNlp 往返）。
  - StepExpanderTest 增 outBindingsRewrite（asset.outputs + ref.outBindings 重写提取步 output 为调用方 runtime）。
- 引擎：`npx tsc` **EXIT=0**；`steps-dispatch.test.ts` **11/11**（增 isExtractOp/recordRuntimeOutput/renderStepWithRuntime/提取→引用端到端）。
- 前端：`steps.test.ts` **11/11**；ReadLints（StepsEditor/create/detail/step-groups/api/cases/api/step-groups/utils/steps，error）→ **零错误**。
- 插件：`node --check export-test-case.js` → **通过**。
- Phase 3/4 改动文件：
  - 引擎 `core/steps-dispatch.ts`（isExtractOp/renderStepWithRuntime/recordRuntimeOutput）、`core/yaml-runner.ts`（runNlp steps 循环 runtime）；测试 `tests/steps-dispatch.test.ts`。
  - 后端 `service/StepExpander.java`（applyOutBindings）、`util/Steps.java`（toJson/migrateFromNlp）、`service/TestCaseService.java`（migrateNlpToStepsBatch）、`controller/TestCaseController.java`（/migrate-steps、/nlp-to-steps/stream）、`service/YamlGeneratorService.java`（STEPS_SYSTEM_PROMPT/generateStepsStream）、`model/CreateAndExecuteRequest.java`+`DebugExecuteRequest.java`（steps）、`service/CreateAndExecuteService.java`+`DebugExecutionService.java`（透传）。
  - 前端 `api/cases.ts`（streamNlpToSteps）、`views/create/index.vue`（AI 生成步骤）、`components/steps/StepsEditor.vue`（运行时面板）。
  - 插件 `scripts/export-test-case.js`（collectCheckedSteps + payload steps）。

## Phase 3/4 未验证项（由用户自行执行）

- runtime 提取→后续引用、ref 出参写调用方 runtime 的执行期端到端未实测。
- nlp-to-steps AI 生成需真实 AI 配置；AI 失败降级路径已实现但未实测。
- 插件导出 steps 需重新加载插件后联调。