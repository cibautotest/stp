# 步骤编排（统一步骤列表取代整段 NLP/YAML 真相源）

## 为什么改

当前用例以「整段 NLP 文本（一步一行）+ 平行 YAML 脚本 + NLP/YAML/CODE 执行方式」为真相源：

- 步骤模型很薄：前端 `StepBubbles` 一步=一行 NLP，操作类型只存 sessionStorage 不落库，步骤上下文按「NLP 非空行 0-based 序号」稀疏 JSON 脆弱耦合文本行，改行即需迁移。
- YAML 是平行的第二套执行形态（`yaml_flow` 字段 + 流式生成 + 只读脚本面板 + 模式单选），与「步骤」割裂，测试人员要在文本/脚本/模式之间来回切换，认知负担重。
- 缺少结构化复用：无步骤组资产、无 ref/group 展开、无运行时变量（提取结果无法被后续步骤引用）。

经 grill-me 15 问逐项定稿 + 多轮静态原型（`docs/prototypes/step-orchestration-v1.html`）验证交互后，确定以「统一步骤列表（steps JSON 数组）」为唯一真相源，自然语言只是其中一种步骤类型（act），执行模式保持 NLP 不变、引擎按 opType 分发。本变更把该方案落地为真实代码。

## 改什么

1. **数据模型**：`test_cases` 新增 `steps`（JSON 数组）作为唯一真相源；每步含稳定 `id/type/name/params/description/cacheable/output`。`nlp` 字段由步骤列表派生拼接，供插件/搜索/旧消费方读取。`stepContexts` 行号耦合废弃（后续可删）。
2. **类型词汇表**：用户可见类型用 Midscene 官方短名（act/gotoUrl/tap/input/hover/rightClick/doubleClick/clearInput/scroll/keyboardPress/assert/waitFor/sleep/query/boolean/number/string/ask/javascript/recordToReport + 文件三件套 uploadFile/downloadFile/assertFile）；结构化意图类型 select/datePicker/check（编译为 aiAct）；导航 reload/goBack/goForward；定位 locate。本地步骤组 group 与项目级资产引用 ref 为后续阶段。
3. **执行架构**：`executionMode` 保持 NLP 不新增模式值；下发载荷增强为可选 `steps` 数组（opType + intent + params）。引擎 `runNlp` 进化为逐步骤 opType 分发器：默认 aiAct(intent)，提取→aiQuery、断言→aiAssert、精确单动作→aiTap 等；无 steps 时退回现有按行 aiAct（存量兼容）。新链路不产 YAML；YAML 仅留登录阶段与存量旧轨。
4. **前端**：用例创建/详情以「步骤编排编辑器」取代 NLP 文本/YAML 脚本编辑；隐藏 YAML 脚本面板、脚本生成入口、执行方式单选（固定 NLP）。步骤卡片收缩态仅显示类型+名称，展开态类型选择器+按类型参数表单+名称输入框；二级添加菜单（分组→类型，body 级 portal 防裁剪）；内联执行预览（步骤行↔派生 NLP 逐行对齐，白底黑字）；步骤搜索定位。
5. **后续阶段（本变更不在首期实现）**：步骤组资产库（项目级新表/新页面/版本快照/影响面/禁删）、ref/group 编译期递归内联展开（环检测+深度≤5）、runtime 变量作用域（提取写 `${runtime.*}`、后续步骤动态解析）、存量 NLP 机械迁移工具、用例有效内容哈希计入展开资产内容。

## 影响范围

- `backend/platform-service/`：Flyway 迁移（`test_cases.steps`）、`TestCase` 实体、创建/更新接口接收 steps 并派生 nlp、`CaseContentDigest` 计入 steps、`TestCaseService.computeVariableRefs` 扫描 steps、`CaseExecutionService.buildExecuteRequest` 下发 steps、`ExecuteRequest.steps`。
- `execute-service/`：`steps` 字段四层同步 + zod/openapi 两套 schema、opType 分发器、step_progress 上报；无 steps 退回按行 aiAct。
- `frontend/`：步骤编排编辑器组件、创建/详情页接入、隐藏 YAML/脚本/执行方式 UI、api/types 增 steps。
- 部署：新增 Flyway 脚本（随 jar 启动自动迁移）、platform-service jar、前端 dist、execute-service dist 与执行镜像重建发布（见 AGENTS.md 7.1）。

## 非目标（首期）

- 不实现步骤组资产库与 ref/group 展开（后续阶段）。
- 不实现 runtime 变量作用域（后续阶段）；首期提取步执行 aiQuery 但暂不写运行时变量。
- 不做存量 NLP/YAML 强制迁移；存量 NLP 用例无 steps 时按现有按行 aiAct 兼容执行，YAML 旧轨保留。
- 不引入控制流（if/loop）、CSS/XPath 选择器步骤、拖拽/多 tab（随 Midscene 升级）。
- 不删除后端登录阶段 YAML 与存量 YAML 执行路径（仅前端隐藏 YAML 相关 UI）。