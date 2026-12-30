# 验收结论报告：step-orchestration（Phase 1 · 核心垂直切片）

## 结论

Phase 1 核心垂直切片**功能开发完成，编译/类型/单测验证通过**。统一步骤列表（steps JSON）成为用例唯一真相源：后端接收/派生/哈希/下发，引擎按 opType 分发（无 steps 退回按行 aiAct 兼容存量），前端创建/详情以 StepsEditor 编排并隐藏 YAML/脚本/执行方式 UI。步骤组资产库、runtime 变量、ref/group 展开、存量迁移工具按用户确认放 Phase 2-4。

## 验证汇总（详见 evidence.md）

| 层 | 命令 | 结果 |
|---|---|---|
| 后端编译 | `mvn -q -pl platform-service -am compile -DskipTests` | EXIT=0 |
| 后端单测 | StepsTest + CaseContentDigestTest | 8 通过 |
| 引擎类型 | `npx tsc` | EXIT=0 |
| 引擎单测 | steps-dispatch.test.ts | 7/7 |
| 前端单测 | steps.test.ts | 8/8 |
| 前端诊断 | ReadLints（改动文件，error） | 零错误 |

端到端联调按 AGENTS.md 不要求 AI 执行，由用户自行验证。

## 执行镜像评估结论（AGENTS.md 7.1，强制）

**需要重新构建并发布执行镜像。** 理由：本次修改 `execute-service/src/**` 涉及容器内运行行为——
- `core/steps-dispatch.ts`（新 opType 分发器）、`core/yaml-runner.ts`（runNlp steps 分支）、`core/worker.ts`（steps 解构/渲染/分发）、`core/step-plan.ts`（steps 计划）；
- `models/test-case.ts`、`queue/interface.ts`、`core/execution-record.ts`（steps 字段四层同步）；
- `api/schemas.ts`、`api/openapi-schemas.ts`（steps/stepContexts schema，作业模式 job/schema.ts 继承）。

平台纳管节点容器作业（job-main.ts → job/runner.ts → Worker.execute）与本地链路共用上述代码，steps 分发直接影响容器内执行，故必须重建镜像。

构建发布步骤（内网按 `docs/执行节点纳管-部署与使用说明.md` 传基础镜像参数）：
```bash
cd execute-service
npm run build                                   # 本地执行机 dist
docker build --build-arg BASE_IMAGE=<执行基础镜像>:<基础版本> -t <镜像地址>:<新版本> .
# 推送制品库或分发/导入执行节点
# 平台「执行节点」页或 POST /api/platform/nodes/engine-images 发布新版本，节点心跳后拉取
```
基础镜像（Dockerfile.base）仅首次或 Chrome/npm 依赖变化时重建；本次无依赖变化，复用现有基础镜像。

## 本次部署清单

| 改动层 | 产物 | 说明 |
|---|---|---|
| `backend/**.java` + `sql/V20261230__*.sql` | platform-service jar | `mvn -pl platform-service -am package -DskipTests`；Flyway 随启动自动迁移（无需手工跑 SQL） |
| `execute-service/src/**` | 执行引擎 dist + **执行镜像重建发布** | 见上节 |
| `frontend/src/**` | 前端 dist | `npm run build` |
| `openspec/**` | 无需部署 | 仅本地开发资产 |

部署后提醒验收：API 健康 + 登录冒烟 + 创建 steps 用例执行 + 插件重新加载（插件本期未改，无需重建）。

## 已知限制 / 后续阶段

- Phase 1 提取步执行 aiQuery 等但暂不写 runtime 作用域（Phase 3）；`${runtime.*}` 后续步骤动态解析待 Phase 3。
- group/ref 类型与步骤组资产库待 Phase 2；首期 StepsEditor 仅平铺类型化步骤。
- 存量 NLP 用例无 steps 时按行 aiAct 兼容执行；机械迁移工具待 Phase 4。
- 插件导出仍走 nlp（CreateAndExecute/Debug 透传 steps 待 Phase 4）。
- 前端 NLP 文本类「AI 优化/智能参数化」按钮首期隐藏（Phase 4 以 nlp-to-steps 形式回归）。

## 保留项确认（用户关注，2026-12-30 修正）

「隐藏 YAML」仅限 YAML 相关，以下功能**完整保留**：
- **代码录制**：NLP（含 steps）执行成功后自动录制 Playwright 脚本（`worker.recordAndUploadScript` 未改动；steps 在 NLP 模式下执行，录制条件满足）。
- **前端 Playwright 代码展示**：ScriptPanel 增 `hide-yaml` prop，仅隐藏 YAML 页签，Playwright 页签（编辑/诊断/保存脚本/STALE 提示）保留并默认展示。
- **CODE 执行**：详情页 `code-mode-available=codeModeAvailable` 恢复（按录制状态可用）；handleSave 按 `executionMode.value`（NLP/CODE）保存；后端更新接口移除「steps 存在强制 NLP」，尊重入参执行方式。
- 修正后复核：后端 mvn compile EXIT=0；ScriptPanel.vue / detail/index.vue ReadLints 零错误。

## Phase 2 结论（步骤组资产库 + ref/group 展开，2026-12-30）

Phase 2 **功能开发完成，编译/单测验证通过**：
- 后端：step_group + step_group_version 表（Flyway V20261231）；StepGroupService（CRUD/保存自动版本快照/回滚/影响面/被引用禁删/入参签名校验/fork）；StepGroupController；StepExpander（group 本地嵌套 + ref 资产活引用编译期递归内联展开，环检测+深度≤5+${arg.P} 实参绑定+来源标注）；buildExecuteRequest 展开后下发平铺 steps；CaseContentHasher 把展开内容计入哈希（资产改→引用用例 STALE）；refreshVariableRefs 扫描展开步骤。
- 前端：步骤资产页（/step-groups + 菜单）含编辑抽屉/版本/影响面/Fork/删除；StepsEditor 增 group 递归嵌套卡片、ref 资产选择+实参绑定、存为步骤组。
- 验证：后端 mvn compile EXIT=0 + StepExpanderTest/StepGroupSignatureTest/StepsTest/CaseContentDigestTest 通过；前端 steps.test 11/11 + 改动文件零诊断。

### Phase 2 执行镜像评估（AGENTS.md 7.1）

**Phase 2 无需为引擎额外重建镜像**：ref/group 展开完全在后端（StepExpander）完成，引擎收到的仍是平铺 steps（Phase 1 已支持 opType 分发）。引擎 `execute-service/src` 本期未改动，沿用 Phase 1 重建的执行镜像版本即可。

### Phase 2 部署清单

| 改动层 | 产物 | 说明 |
|---|---|---|
| `backend/**.java` + `sql/V20261231__*.sql` | platform-service jar | Flyway 随启动自动建 step_group/step_group_version 表 |
| `frontend/src/**` | 前端 dist | `npm run build`（含步骤资产页 + StepsEditor group/ref） |
| `execute-service` | 无本期改动 | 沿用 Phase 1 执行镜像 |

### Phase 2 已知限制 / 后续

- ref 出参绑定（outBindings → 调用方 runtime）与 runtime 变量作用域待 Phase 3；本期 ref 仅展开步骤+入参绑定，出参映射字段已落库但未在执行期写 runtime。
- 资产「入参签名变更校验」覆盖必填无默认入参的引用方绑定；类型变更等更细粒度校验后续增强。
- 端到端联调（建资产→ref 引用→执行展开→资产改触发 STALE）由用户自行验证。

## Phase 3/4 结论（runtime 作用域 + 迁移/AI 生成/插件，2026-12-30）

Phase 3+4 **功能开发完成，编译/类型/单测验证通过**：
- **Phase 3 runtime**：引擎执行期 runtime Map，提取步（aiQuery/aiBoolean/aiNumber/aiString/aiAsk/aiLocate）结果写 `${runtime.*}`，后续步骤逐步动态渲染（renderStepWithRuntime，替代一次性渲染）；StepExpander.applyOutBindings 按 asset.outputs + ref.outBindings 把资产提取步 output 重写为调用方 runtime；前端预览增运行时变量面板。
- **Phase 4 迁移/AI/插件**：Steps.migrateFromNlp + migrateNlpToStepsBatch + POST /cases/migrate-steps（存量 NLP 机械迁移，缓存键不变）；YamlGeneratorService.generateStepsStream（保守结构化 STEPS_SYSTEM_PROMPT）+ POST /cases/nlp-to-steps/stream（AI 失败降级机械 act 步）+ 前端创建页「AI 生成步骤」；CreateAndExecute/Debug 透传 steps；插件 collectCheckedSteps 映射结构化 act 步 + payload 传 steps。stepContexts 不再是编辑真相源（后端保留兼容）。
- 验证：后端 mvn compile EXIT=0 + StepsTest/StepExpanderTest/StepGroupSignatureTest/CaseContentDigestTest 通过；引擎 tsc EXIT=0 + steps-dispatch.test 11/11；前端 steps.test 11/11 + 改动文件零诊断；插件 node --check 通过。

### Phase 3/4 执行镜像评估（AGENTS.md 7.1，强制）

**需要重新构建并发布执行镜像。** Phase 3 修改 `execute-service/src/core/steps-dispatch.ts`（runtime 工具）与 `core/yaml-runner.ts`（runNlp steps 循环 runtime 作用域），属容器内运行行为改动（纳管节点容器作业共用 Worker.execute）。构建发布步骤同 Phase 1（`npm run build` + `docker build --build-arg BASE_IMAGE=… -t <镜像>:<新版本>` + 平台发布引擎镜像）；无依赖变化，复用现有基础镜像。

### Phase 3/4 部署清单

| 改动层 | 产物 | 说明 |
|---|---|---|
| `backend/**.java` | platform-service jar | 迁移接口/nlp-to-steps SSE/steps 透传/outBindings |
| `frontend/src/**` | 前端 dist | AI 生成步骤 + 运行时面板 |
| `execute-service/src/**` | 引擎 dist + **执行镜像重建发布** | runtime 作用域（Phase 3） |
| `测试用例可视化插件-v1.92/**` | 插件重新打包/加载 | collectCheckedSteps + payload steps |

### Phase 3/4 已知限制

- runtime 提取→引用、ref 出参写调用方 runtime 的执行期端到端由用户自行验证。
- nlp-to-steps AI 生成需真实 AI 配置；AI 失败降级机械 act 步已实现。
- 插件步骤日志承载意图文本，映射为 act 步（opType=aiAct 意图驱动）；更细粒度类型化映射待 Playground 提供结构化动作类型。
- 至此 Phase 1-4 全部完成；Midscene 1.21.3 升级（dragAndDrop/多tab/参考图/aiContexts）为独立后续变更。