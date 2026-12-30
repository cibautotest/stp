# 设计说明：步骤编排（统一步骤列表取代整段 NLP/YAML 真相源）

> 依据：grill-me 15 问定稿方案（项目记忆 ide-d201a01d）+ 静态原型 `docs/prototypes/step-orchestration-v1.html` 多轮交互验证 + 当前代码现状调研。分阶段实施，首期为核心垂直切片。

## 1. 数据模型

### 1.1 步骤对象（唯一真相源）

`test_cases.steps` 为 JSON 数组，每个元素：

```jsonc
{
  "id": "s1",                 // 稳定 id（前端生成，落库持久化，区别于现有 sessionStorage 临时 id）
  "type": "act",              // 类型短名（见词汇表）
  "name": "选择付款账户",      // 步骤名称（收缩态/搜索/预览展示；可空，空时回退 description）
  "params": { "text": "…" },  // 按类型的参数（见类型注册表）
  "description": "…",         // 可选，派生 NLP 行/补充说明
  "cacheable": true,          // 默认 true；提取类与 datePicker 默认 false（动态）
  "output": "runtime.txnId"   // 仅提取类（query/boolean/number/string/ask/locate），后续阶段写 runtime
}
```

- 公共字段最小集：`id/type/name/params/description/cacheable/output`。首期不做步骤级 continueOnError 与步骤级截图开关。
- `nlp` 字段由步骤列表派生拼接（每步 `descOf` 一行），供插件/搜索/旧消费方读取；保存时后端重算覆盖。
- `stepContexts`（按 NLP 行号稀疏 JSON）废弃：步骤上下文并入步骤对象（后续阶段以 `params.context` 承载）；首期保留列但不再作为编辑真相源。

### 1.2 类型注册表（短名 → 分组 / opType / 参数）

| 分组 | 类型 | opType | 关键参数 |
|---|---|---|---|
| 自由意图 | act（默认推荐） | aiAct | text |
| 导航 | gotoUrl / reload / goBack / goForward | gotoUrl / reload / goBack / goForward | url（gotoUrl）；其余无参 |
| 交互 | tap / input / hover / rightClick / doubleClick / clearInput / scroll / keyboardPress | aiTap / aiInput / aiHover / aiRightClick / aiDoubleClick / aiClearInput / aiScroll / aiKeyboardPress | locate（+value/mode、direction/distance、key） |
| 交互·结构化意图 | select / datePicker / check | aiAct（编译为意图） | select{locate,option}、datePicker{locate,date}、check{locate,state} |
| 断言与等待 | assert / waitFor / sleep | aiAssert / aiWaitFor / sleep | assertion / condition+timeout / ms |
| 数据提取 | query / boolean / number / string / ask | aiQuery / aiBoolean / aiNumber / aiString / aiAsk | demand/prompt/question + output |
| 文件 | uploadFile / downloadFile / assertFile | 引擎自定义 | filePath/target、target/savePath、fileName/expectation |
| 高级 | javascript / recordToReport / locate | evaluateJavaScript / recordToReport / aiLocate | code / title / locate+output |
| 步骤组合（后续） | group | （展开） | steps[]（本地嵌套） |
| 资产引用（后续） | ref | （展开） | assetId + bindings + outBindings |

- 结构化意图类型（select/datePicker/check）：Midscene 1.12.2 无专用下拉/日期/勾选 agent 方法，按 act-first 哲学编译为 `aiAct(intent)`，专用参数表单仅提升可发现性与结构化编辑。
- `datePicker` 与提取类默认 `cacheable:false`（动态数据新鲜）；其余默认 true。
- dragAndDrop / 多 tab / 参考图提示词 / 按 API 粒度 aiContexts 随 Midscene 升级（1.21.3 独立变更）补入，首期不做。

### 1.3 数据库迁移（Flyway，强制）

- 新增 `sql/V20261230__add_test_case_steps.sql`（版本号 > 当前最大 20261224）：`ALTER TABLE test_cases ADD COLUMN steps LONGTEXT NULL COMMENT '统一步骤列表 JSON（唯一真相源）';`
- 后续阶段：步骤组资产表 `step_group`（项目级，照 login_methods 模式）+ 版本快照表；runtime 不落库（执行期）。
- 约束：`CREATE TABLE IF NOT EXISTS`；禁 `USE`/`SQL_LOG_BIN`/`GTID_PURGED`；UTF-8 无 BOM；不改已执行脚本。

## 2. 后端设计

### 2.1 实体与接口

- `TestCase` 增 `steps`（String，JSON）。`types` 前端镜像。
- 创建/更新接口接收 `steps`：
  - 有 steps：以 steps 为真相源，后端派生 `nlp`（每步 descOf 拼接）覆盖入参 nlp；`executionMode` 固定 NLP。
  - 无 steps（存量/旧客户端）：维持现有 nlp 标准化逻辑（兼容）。
- `CaseContentDigest.digest`：由 `sha256(nlp + sep + yamlFlow)` 改为计入 steps（`sha256(nlp + sep + yamlFlow + sep + steps)`），保证 steps 变更触发录制脚本 STALE。
- `TestCaseService.computeVariableRefs`：扫描范围加入 steps（递归 params，后续含 group 子步）。
- 变量解析时机不变：平台只解析不渲染（`ParameterService`），引擎渲染。

### 2.2 执行下发

- `ExecuteRequest` 增 `steps`（`List<StepPayload>`，StepPayload={id,type,name,opType,intent,params,cacheable,output}）。
- `CaseExecutionService.buildExecuteRequest`：有 steps 时下发 steps（opType 由类型注册表映射），executionMode=NLP；nlp 仍下发（兼容/派生）。无 steps 时维持现状。
- 首期不做 ref/group 展开（后端展开器后续阶段）；steps 为平铺类型化步骤。
- 登录注入、targetUrl 解析、参数分片缓存、STALE 保护沿用现状。
- 多入口（CreateAndExecuteService/DebugExecutionService）首期同步透传 steps（字段同步风险点，需一致）。

## 3. 执行引擎设计

### 3.1 字段同步（四层 + 两套 schema）

`steps` 必须同步：
1. `models/test-case.ts` TestCaseInput
2. `queue/interface.ts` QueueTask
3. `core/execution-record.ts` toQueueTask（orchestrator 两处 enqueue 共用）
4. `core/worker.ts` 解构传 runner
5. `api/schemas.ts` zod（executeSync/Async）
6. `api/openapi-schemas.ts` JSON schema（`additionalProperties:false`，必须显式声明 steps，否则被 AJV 剥离）
7. `job/schema.ts`（继承 executeAsyncSchema，自动获得）

### 3.2 opType 分发器

- `yaml-runner.ts` 新增 `runSteps(steps, …)`：有 steps 时替代按行 aiAct。逐步：
  - 推 `step_progress`；
  - 按 opType 分发：默认 `agent.aiAct(intent, opts)`；aiTap/aiInput/aiHover/aiRightClick/aiDoubleClick/aiClearInput/aiScroll/aiKeyboardPress → 对应 agent 方法；aiAssert/aiWaitFor → 对应方法；aiQuery/aiBoolean/aiNumber/aiString/aiAsk → 对应方法（首期 output 暂不写 runtime）；aiLocate → agent.aiLocate；sleep → page.waitForTimeout；javascript → agent.evaluateJavaScript；gotoUrl/reload/goBack/goForward → page 原生；uploadFile/downloadFile/assertFile → 复用引擎自定义文件步骤。
  - `cacheable:false` 步传 `{cacheable:false}`；deepLocate 注入动作调用级。
- 无 steps：退回现有 `runNlp` 按行 aiAct（存量兼容，零回归）。
- 登录阶段 `runLoginStage` 现状不动（独立缓存 login_{methodId}、generateReport:false、同 page 继续业务、cache-status 回调）。
- 缓存：沿用 `cache:{id}` 机制，平台下发 cacheContent 落盘、执行后回写。
- runtime 变量作用域（后续阶段）：执行期维护 runtime Map，提取步写 `${runtime.*}`，后续步骤动态解析（替代一次性渲染）。

### 3.3 步骤计划/上报

- `step-plan.ts` 增 steps 模式计划构建（每步 index/label/phase=business）；StepReporter 上报沿用。
- 录制脚本生成（CodeRecorder）首期对 steps 模式按 opType 翻译（后续完善）；STALE 哈希计入 steps。

## 4. 前端设计

### 4.1 步骤编排编辑器（新组件）

- 新增 `components/steps/StepsEditor.vue`（Vue3 `<script setup>` + Element Plus，移植原型交互）：
  - 步骤卡片：收缩态头部仅「类型徽章 + 名称」（无名回退描述）；展开态头部名称输入框 + 类型选择器，且**类型徽章与类型选择器合一**（展开时徽章本身即下拉选择器，避免重复展示），body 按类型参数表单；行内操作悬浮显示、仅突出「不缓存」异常态。
  - 二级添加菜单：一级分组（9 组）→ 悬停弹类型子菜单；body 级 fixed portal 防 overflow 裁剪；菜单内部滚动不关闭、页面滚动关闭。
  - 拖拽排序/复制/上移下移/删除；全部展开/收起。
  - 步骤搜索：双行结果（序号|类型|名称|定位 / 命中片段高亮），定位展开。
  - 内联执行预览：不跳页，进入默认全收起，步骤行↔派生 NLP 逐行对齐（白底黑字）。
- 纯逻辑 `utils/steps.ts`：类型注册表、descOf、stepsToNlp/nlpToSteps、defaultCacheable、变量扫描。Vitest 覆盖。
- 首期编辑器支持平铺类型化步骤；group/ref 嵌套与资产引用后续阶段。

### 4.2 页面接入与 YAML 隐藏

- 创建页 `views/create/index.vue`：以 StepsEditor 取代 NLP 文本/StepBubbles 编辑；提交 steps（executionMode 固定 NLP）。
- 详情页 `views/detail/index.vue`：以 StepsEditor 取代 desc-pane 文本/气泡编辑；**仅隐藏 YAML 相关**——ScriptPanel 传 `hide-yaml`（隐藏 YAML 页签，**保留 Playwright 录制脚本展示页签**：编辑/诊断/保存脚本）、「根据描述重新生成脚本」按钮 + AiScriptGeneratorDialog、执行方式中的 YAML 选项（`yaml-available=false` 禁用）、替换预览中的 YAML 行。**保留** CODE 执行（`code-mode-available=codeModeAvailable`）、NLP 执行成功自动录制链路（worker.recordAndUploadScript 不变）、执行方式 NLP/CODE 选择（handleSave 按 executionMode.value 保存，后端更新不强制 NLP）。保留登录方式管理、用例变量、执行配置、缓存、执行记录、报告入口。
- 保存：updateCase 提交 steps；执行：强制 NLP，下发 steps。
- `api/cases.ts`/`types/index.ts`：create/update 增 steps；TestCase 类型增 steps。
- 后端登录 YAML/存量 YAML 旧轨保留（仅前端隐藏 UI）。

## 5. 分阶段任务

- **Phase 1（首期·核心垂直切片）**：steps 数据模型 + 迁移；后端接收/派生/哈希/变量扫描/下发；引擎 steps 同步 + opType 分发器（常用类型）+ 存量 NLP 兼容；前端 StepsEditor + 创建/详情接入 + 隐藏 YAML UI。
- **Phase 2**：步骤组资产库（step_group 表/服务/控制器/前端资产页/版本快照/影响面/禁删/签名校验）+ ref/group 编译期递归内联展开（环检测+深度≤5）+ 哈希计入展开资产。
- **Phase 3**：runtime 变量作用域（提取写 runtime、后续步骤动态解析）+ 出参绑定。
- **Phase 4**：存量 NLP 机械迁移工具（复用 standardize-batch 入口）+ stepContexts 清理 + AI 生成流改产步骤草稿（nlp-to-steps/stream）。

## 6. 关键决策与理由

- **executionMode 保持 NLP**：不新增模式值，避免存量/计划/报告的模式分支扩散；steps 是 NLP 模式的结构化增强。
- **nlp 派生保留**：插件导出、搜索、旧消费方仍读 nlp；steps 为编辑真相源，nlp 为派生视图。
- **仅隐藏 YAML UI、保留后端旧轨**：存量 YAML 用例与登录阶段 YAML 不受影响，降低回归风险（用户确认）。
- **结构化意图类型编译为 aiAct**：尊重 Midscene 1.12.2 能力面（无专用下拉/日期方法），act-first 意图驱动。
- **前端新组件而非改 StepBubbles**：现有 StepBubbles 绑定「一行 NLP」薄模型，新模型需类型化参数表单/名称/嵌套，新建 StepsEditor 复用其拖拽/占位符模式更清晰。
- **分阶段**：跨三层 + DB 的大型功能，先打通单用例步骤编排核心闭环，资产/runtime/迁移迭代（用户确认）。

## 7. 完成定义（按 AGENTS.md）

后端 `mvn compile` 通过 + 引擎 `npx tsc` 通过 + 前端改动文件零诊断 + 覆盖改动的基础单测通过；不要求 AI 端到端验证（由用户明确要求后再做）。执行端改动须按 AGENTS.md 7.1 评估执行镜像重建发布。