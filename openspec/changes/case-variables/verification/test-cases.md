# 验收用例：case-variables

编号规则：`CV-BE-*` 后端单元测试，`CV-FE-*` 前端单元测试，`CV-API-*` 接口实测，`CV-E2E-*` 端到端。

## 单元测试

| 编号 | 覆盖点 | 预期 | 代码位置 | 状态 |
|---|---|---|---|---|
| CV-BE-01 | 用例变量规范化：叶子转字符串、空白为空、`{}` 表示清空 | 规范化结果符合预期 | `CaseVariablesTest.normalizeLeaves` | 通过 |
| CV-BE-02 | 顶层保留名 `case` / `env` 被拒绝，非顶层不受限 | 抛 IllegalArgumentException，含"保留名" | `CaseVariablesTest.normalizeRejectsReserved` | 通过 |
| CV-BE-03 | 沿用环境变量的结构校验 | 非对象、非法 JSON、非法键名被拒绝 | `CaseVariablesTest.normalizeKeepsVariableRules` | 通过 |
| CV-BE-04 | 嵌套对象与数组展开为路径表，非法内容返回空表 | 路径表正确 | `CaseVariablesTest.variablesOfFlattens` | 通过 |
| CV-BE-05 | 前缀拆分：`case.` / `env.` 之后有内容才算前缀 | 拆分结果符合预期 | `CaseVariablesTest.splitPrefix` | 通过 |
| CV-BE-06 | 来源表与变量树对齐 | 缺失按手工，已删除的剔除 | `CaseVariablesTest.alignSources` | 通过 |
| CV-BE-07 | 环境变量顶层名 `case` / `env` 被拒绝 | 创建环境 400，规范化抛异常 | `EnvironmentServiceTest.reservedTopLevelNameRejected` | 通过 |
| CV-BE-08 | `case.` 取用例变量、`env.` 取环境变量，同路径各取各的 | 值与来源正确 | `CaseVariableResolutionTest.prefixedSources` | 通过 |
| CV-BE-09 | 不带前缀只查环境变量，不回退；用例变量有同路径时给出改写建议 | 未解析 + suggestions | `CaseVariableResolutionTest.unprefixedNeverFallsBack` | 通过 |
| CV-BE-10 | 环境里有同名变量时取环境值且不给建议 | 无 suggestions | `CaseVariableResolutionTest.unprefixedUsesEnv` | 通过 |
| CV-BE-11 | 执行传入按占位符原文覆盖，两边互不影响 | 来源为 override | `CaseVariableResolutionTest.overrideByKey` | 通过 |
| CV-BE-12 | 用例未选环境：`env.` 未解析，`case.` 照常取值 | 符合预期 | `CaseVariableResolutionTest.noEnvironment` | 通过 |
| CV-BE-13 | 用例变量不存在的路径计入未解析，解析链按来源只填一级 | 符合预期 | `CaseVariableResolutionTest.missingCasePath` | 通过 |
| CV-BE-14 | 单独的 `${case}` / `${env}` 不算前缀 | 按环境变量处理 | `CaseVariableResolutionTest.barePrefixIsPlainName` | 通过 |
| CV-BE-15 | 无用例变量时与存量行为一致 | 结果相同 | `CaseVariableResolutionTest.legacyBehaviourUnchanged` | 通过 |
| CV-BE-16 | 执行链路解析用例变量，不带前缀的同名引用不回退 | 下发参数表与告警正确 | `CaseExecutionParameterTest.caseVariablesResolved` | 通过 |
| CV-BE-17 | 登录方式里的 `${case.` 下发前转为转义形式并告警 | 原样输出 + 告警 | `CaseExecutionParameterTest.loginCaseRefNeutralized` | 通过 |
| CV-BE-18 | 候选变量名带来源前缀，同路径两边都有时 `requireChoice` | variable 为空、候选齐全 | `NlpParameterizationCaseVariableTest.qualifiedNames` | 通过 |
| CV-BE-19 | 只有一边有时直接选中 | 不要求选择 | `NlpParameterizationCaseVariableTest.singleSourceNoChoice` | 通过 |
| CV-BE-20 | 路径不同、值相同：沿用同值多候选 | 不要求选择 | `NlpParameterizationCaseVariableTest.differentPathsSameValue` | 通过 |
| CV-BE-21 | `rankOptions` 对待选择条目列出两边候选 | 两个选项 | `NlpParameterizationCaseVariableTest.rankOptionsForChoice` | 通过 |
| CV-BE-22 | 未选择来源不替换，选择后按选择替换 | 文本符合预期 | `NlpParameterizationCaseVariableTest.applyRespectsChoice` | 通过 |
| CV-BE-23 | 跨来源同路径判定、顶层名查重、省略前缀时按唯一来源补全 | 符合预期 | `NlpParameterizationCaseVariableTest.helpers` | 通过 |
| CV-BE-24 | 来源标签 | 用例变量 / 环境变量 | `NlpParameterizationCaseVariableTest.sourceLabel` | 通过 |
| CV-BE-25 | 无用例变量时环境变量候选带 `env.` 前缀 | 符合预期 | `NlpParameterizationCaseVariableTest.envOnly` | 通过 |
| CV-FE-01 | 前缀拆分与来源判定 | 符合预期 | `placeholderCaseVariables.test.ts`（splitVariableName / variableSourceOf） | 通过 |
| CV-FE-02 | 虚拟变量树的标记与分组 | 符合预期 | 同上（namespacedTree） | 通过 |
| CV-FE-03 | `${` 后合并列出两套变量并标注来源；只有一套时只列一套；前缀内继续逐级补全 | 符合预期 | 同上（suggestPaths） | 通过 |
| CV-FE-04 | 纯环境变量树的联想行为不变 | 路径不带前缀 | 同上（suggestPaths 末条） | 通过 |
| CV-FE-05 | 选中后插入带前缀的路径 | `env.柜员}` / `case.订单.` | 同上（insertTextFor） | 通过 |
| CV-FE-06 | 本地状态判定：`case.` 查用例变量，不带前缀只查环境变量 | 符合预期 | 同上（本地状态判定） | 通过 |
| CV-FE-07 | 不带前缀且用例变量有同路径时给出改写建议 | suggestions 正确 | 同上（本地状态判定） | 通过 |
| CV-FE-08 | 改写只替换整名匹配且未转义的占位符 | 符合预期 | 同上（rewritePlaceholder） | 通过 |

## 接口实测

| 编号 | 步骤 | 输入 | 预期 | 状态 |
|---|---|---|---|---|
| CV-API-01 | 登录后创建用例 | `caseVariables = {"订单":{"编号":"1001"}}` | 201，读回 `caseVariables` 同结构 | 用户确认通过 |
| CV-API-02 | 创建用例 | `caseVariables = {"case":{"x":"1"}}` | 400，含"保留名" | 用户确认通过 |
| CV-API-03 | 更新用例 | `caseVariables = "{}"` | 读回为空表 | 用户确认通过 |
| CV-API-04 | 保存环境 | `variables = {"env":"1"}` | 400，含"保留名" | 用户确认通过 |
| CV-API-05 | `POST /api/platform/params/resolve` | `caseVariables` + 文本 `${case.订单.编号} ${env.baseUrl} ${订单.编号}` | `values` 含 `case.订单.编号`、`baseUrl`；`订单.编号` 未解析且 `suggestions` 给出 `case.订单.编号` | 用户确认通过 |
| CV-API-06 | `POST /api/platform/parameterize/propose/local` | 两边都有 `客户.姓名=张三`，NLP 含"张三" | 条目 `requireChoice = true`，`variable = null`，候选两个 | 用户确认通过 |
| CV-API-07 | 执行用例并查看执行下发的参数表 | 用例含 `${case.订单.编号}` | 执行引擎收到的 `params` 含 `case.订单.编号` | 用户确认通过 |

## 端到端

| 编号 | 步骤 | 预期 | 状态 |
|---|---|---|---|
| CV-E2E-01 | 详情页切到"用例变量"页签，添加 `订单.编号 = 1001` 并保存 | 页签显示数量 1，刷新后仍在 | 用户确认通过 |
| CV-E2E-02 | 测试描述输入 `${` | 候选同时出现带"用例变量"标注的 `订单` 与带"环境变量"标注的环境变量；选中后插入 `${case.订单.编号}` | 用户确认通过 |
| CV-E2E-03 | 点击占位符查看解析链 | 显示"执行时传入 → 环境变量 → 用例变量 → 结果"，`case.` 命中用例变量一级 | 用户确认通过 |
| CV-E2E-04 | 手写不带前缀的 `${订单.编号}` | 标黄，提示可改写为 `${case.订单.编号}`，点"改写"后文本更新 | 用户确认通过 |
| CV-E2E-05 | 打开"替换预览" | `case.` 占位符显示为 1001，来源为用例变量 | 用户确认通过 |
| CV-E2E-06 | 登录方式账号里填 `${case.订单.编号}` | 输入框下方提示"登录方式只能引用环境变量"，联想里没有用例变量 | 用户确认通过 |
| CV-E2E-07 | 打开"智能参数化"（环境与用例变量都有 `客户.姓名=张三`，描述含"张三"） | 卡片标"请选择来源"，未选时不能勾选；选择来源后可勾选并采纳 | 用户确认通过 |
| CV-E2E-08 | AI 优化后，"建议参数化"默认选中"加到用例变量"，点击加入 | 用例变量草稿新增该变量，步骤改为 `${case.变量名}` | 用户确认通过 |
| CV-E2E-09 | 用例列表点"执行" | 确认框参数表按"用例变量 / 环境变量 / 取不到值"分组 | 用户确认通过 |
