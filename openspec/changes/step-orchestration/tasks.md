# Tasks

> 分阶段实施。Phase 1 为首期核心垂直切片（用户确认）；Phase 2-4 为后续阶段。checkbox 为进度唯一事实源。

## Phase 1 · 核心垂直切片

### 1. 数据层与后端

- [x] 1.1 Flyway `V20261230__add_test_case_steps.sql`：`test_cases.steps LONGTEXT NULL`
- [x] 1.2 `TestCase` 实体增 `steps`；前端 `types/index.ts` TestCase 增 steps
- [x] 1.3 创建/更新接口接收 steps：有 steps 派生 nlp、固定 NLP、跳过文本标准化；无 steps 维持现状兼容
- [x] 1.4 `CaseContentDigest.digest` 计入 steps（STALE 哈希）
- [x] 1.5 `TestCaseService.computeVariableRefs` 扫描 steps（递归 params）
- [x] 1.6 `ExecuteRequest` 增 `steps`（StepPayload）；`buildExecuteRequest` 有 steps 下发；`parameterTexts/hasPlaceholder` 覆盖 steps 占位符
- [ ] 1.7 CreateAndExecuteService/DebugExecutionService 透传 steps（插件驱动入口，并入 Phase 4；首期主链路经创建+执行 buildExecuteRequest）
- [x] 1.8 后端单元测试（StepsTest / CaseContentDigestTest）

### 2. 执行引擎

- [x] 2.1 `steps` 四层同步：models/test-case.ts、queue/interface.ts、execution-record.ts、worker.ts
- [x] 2.2 两套 schema：schemas.ts zod（stepSchema）+ openapi-schemas.ts（显式 steps/stepContexts 防 AJV 剥离）；job/schema.ts 继承
- [x] 2.3 opType 分发器 steps-dispatch.ts + runNlp steps 分支（默认 aiAct/精确动作/断言/等待/提取/定位/sleep/javascript/导航/文件）；cacheable/deepLocate 注入；step_progress 上报
- [x] 2.4 无 steps 退回 runNlp 按行 aiAct（存量兼容零回归）
- [x] 2.5 step-plan.ts steps 模式计划构建
- [x] 2.6 引擎单元测试（steps-dispatch.test.ts）

### 3. 前端

- [x] 3.1 utils/steps.ts 类型注册表/纯逻辑 + Vitest（steps.test.ts）
- [x] 3.2 components/steps/StepsEditor.vue（卡片/名称顶端/类型选择器+参数表单/二级添加菜单 el-popover/拖拽复制排序删除/搜索/内联预览）
- [x] 3.3 api/cases.ts create/update 增 steps；types 增 steps
- [x] 3.4 创建页接入 StepsEditor（步骤优先，提交 steps；NLP 文本类优化/参数化按钮首期隐藏）
- [x] 3.5 详情页接入 StepsEditor（加载 steps/存量 nlp 派生）；仅隐藏 YAML（ScriptPanel hide-yaml 保留 Playwright 展示/脚本生成入口/AiScriptGeneratorDialog/YAML 执行方式禁用/替换预览 YAML 行）；保留 CODE 执行与录制链路；保存提交 steps、执行方式按 NLP/CODE 选择
- [x] 3.6 前端改动文件零诊断 + 前端单测通过

### 4. 构建与验证

- [x] 4.1 后端 mvn compile（EXIT=0）+ StepsTest/CaseContentDigestTest 通过
- [x] 4.2 引擎 npx tsc（EXIT=0）+ steps-dispatch.test.ts 7/7
- [x] 4.3 前端改动文件零诊断 + steps.test.ts 8/8
- [x] 4.4 verification/ 归档证据；端到端联调由用户自行执行
- [x] 4.5 执行镜像评估结论与部署清单（见 verification/report.md）

## Phase 2 · 步骤组资产库与 ref/group 展开（已完成）

- [x] 2.1 Flyway `V20261231__add_step_groups.sql`：step_group + step_group_version 表（项目级照 login_methods）
- [x] 2.2 StepGroup/StepGroupVersion 实体+Mapper；StepGroupService（CRUD/保存自动版本快照/回滚/影响面/被引用禁删/入参签名校验/fork）；StepGroupController（/api/platform/step-groups）
- [x] 2.3 前端步骤资产页 views/step-groups（路由 /step-groups + sidebarGroups 菜单）+ 编辑抽屉（StepsEditor/入参出参声明）+ 版本/影响面/Fork/删除
- [x] 2.4 StepExpander：group 本地嵌套内联（childId@groupId、source.group）+ ref 资产活引用内联（${arg.P} 实参绑定、source.asset+version），递归环检测+深度≤5；buildExecuteRequest 展开后下发平铺 steps
- [x] 2.5 CaseContentHasher 展开后计入哈希（4 处下发/回写调用点统一）；资产改→引用用例 STALE；refreshVariableRefs 扫描展开步骤（@Lazy 破循环依赖）
- [x] 2.6 StepsEditor group 递归嵌套卡片 + ref 资产选择+实参绑定 + 存为步骤组；utils/steps 增 group/ref 类型与 compose/asset 分组
- [x] 2.7 后端单测（StepExpanderTest 环/深度/group/ref/绑定/缺失资产；StepGroupSignatureTest 签名/引用扫描）+ mvn compile EXIT=0；前端 steps.test 11/11 + 改动文件零诊断

## Phase 3 · runtime 变量作用域（已完成）

- [x] 3.1 引擎执行期 runtime Map：steps-dispatch isExtractOp/recordRuntimeOutput，提取步（aiQuery/aiBoolean/aiNumber/aiString/aiAsk/aiLocate）结果写 ${runtime.*}
- [x] 3.2 后续步骤逐步动态渲染：renderStepWithRuntime（params+runtime 合并），runNlp steps 循环每步执行前实时解析（替代一次性渲染）
- [x] 3.3 ref 出参绑定：StepExpander.applyOutBindings 按 asset.outputs + ref.outBindings 把资产提取步 output 重写为调用方 runtime 变量
- [x] 3.4 前端 StepsEditor 执行预览增运行时变量面板（提取步 output 声明展示）
- [x] 3.5 引擎单测（runtime 判定/写入/动态渲染/提取→引用端到端）+ tsc EXIT=0；后端 outBindings 单测 + compile EXIT=0；前端零诊断

## Phase 4 · 迁移与 AI 生成（已完成）

- [x] 4.1 存量 NLP 机械迁移：Steps.migrateFromNlp（每行→act 步，动态行不缓存）+ TestCaseService.migrateNlpToStepsBatch + POST /cases/migrate-steps（独立入口，仅迁移无 steps 用例，缓存键不变）
- [x] 4.2 stepContexts 不再是编辑真相源（前端 steps UI 不提交；后端保留兼容存量 NLP，不做破坏性删除）
- [x] 4.3 AI 生成步骤草稿：YamlGeneratorService.generateStepsStream（STEPS_SYSTEM_PROMPT 保守结构化 + JSON 数组校验）+ POST /cases/nlp-to-steps/stream（AI 失败降级机械 act 步）；前端 streamNlpToSteps + 创建页「AI 生成步骤」
- [x] 4.4 CreateAndExecuteRequest/DebugExecuteRequest 增 steps + 服务透传（派生 nlp/展开下发）；Chrome 插件 collectCheckedSteps 映射结构化 act 步 + payload 传 steps（node --check 通过）
- [x] 4.5 后端单测（StepsTest 迁移）+ compile EXIT=0；前端 steps.test 11/11 + 零诊断；插件 node --check 通过