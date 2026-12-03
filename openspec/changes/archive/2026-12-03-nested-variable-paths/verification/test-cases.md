# 验收用例清单：嵌套 JSON 变量与路径占位符

覆盖点与代码位置：

| # | 场景 | 步骤 / 输入 | 预期 | 覆盖点 | 代码位置 |
|---|---|---|---|---|---|
| T1 | 嵌套变量保存 | `POST /api/platform/environments`，`variables={"贷款":[{"贷款编号":"1212","贷款金额":2222,"贷款期限（月）":"3333","主贷人":{"姓名":"444"}}],"custName":"张三"}` | 201，原样回读（数字 2222 保持数字） | 嵌套存储 / 类型保留 | `EnvironmentService#normalizeVariables`、`VariablePath#validate` |
| T2 | 非法 key 拒绝 | `variables={"贷款(月)":"1"}` | 400，错误含 `贷款(月)` 与禁止字符清单 | key 字符集 | `VariablePath#keyInvalidReason` |
| T3 | 顶层数组拒绝 | `variables=[1,2]` | 400，`环境变量必须是 JSON 对象` | 顶层必须对象 | `VariablePath#validate` |
| T4 | 路径取值 | `POST /params/resolve`，texts 含 `${贷款[0].贷款编号}`、`${贷款[0].主贷人.姓名}`、`${贷款[0].贷款金额}`、`${custName}` | `values` 含四个路径，`贷款[0].贷款金额="2222"` | 扁平化 + 路径求值 | `VariablePath#flatten`、`ParameterService#resolve` |
| T5 | 引用非叶子 | texts 含 `${贷款[0].主贷人}` | 进入 `unresolved`，带原因 | 只允许叶子 | 同上 |
| T6 | 数组越界 | `${贷款[3].贷款编号}` | 进入 `unresolved` | 越界判定 | 同上 |
| T7 | 语法非法 | `${贷款[01].贷款编号}` | 进入 `unresolved`，原因以 `语法非法` 开头 | 前导零 | `VariablePath#parse` |
| T8 | 未定义路径 | `${nope}` | 进入 `unresolved` | 路径不存在 | `ParameterService#reasonOf` |
| T9 | 转义不解析 | `$${custName}` | 不出现在 values / unresolved | 转义 | `PlaceholderScanner` |
| T10 | 用例参数已移除 | `POST /api/platform/cases` 带 `params` 字段 | 忽略该字段，`test_cases.params` 为 NULL | 移除破坏性变更 | `TestCaseController#create` |
| T11 | 执行下发扁平表 | 含 `${贷款[0].贷款编号}` 的用例 + 绑定环境执行 | `execution_record.params_snapshot = {"贷款[0].贷款编号":"1212"}`，`environment_id` 已写入 | 扁平路径表下发 | `CaseExecutionService#applyParameters` |
| T12 | 未设环境无兜底 | 用例不含环境、脚本含占位符 | 执行告警"未解析占位符"，不再回退默认值 | 移除用例参数 | `ParameterService#resolve`、JUnit `placeholderNoEnvironment` |
| T13 | 列表视图冲突提示 | 已有 `贷款[0].贷款编号` 后新增 `贷款.金额` | 即时提示"贷款 是数组…请写 贷款[0].金额" | 前端实时校验 | `variableTree.ts#buildTree`（`variableTree.test.ts`） |
| T14 | 禁稀疏数组 | 已有 `贷款[0].x` 后新增 `贷款[2].x` | 提示"不能跳号新增" | 数组连续性 | 同上 |
| T15 | 类型保真 | 数字 12 未改动直接保存 | 仍为数字 12；改成 `12.0` 则存字符串 | 列表视图类型 | `variableTree.ts#typedValueOf` |
| T16 | 路径补全 | 光标在 `${贷款[0].` | 候选为 `主贷人 / 贷款编号`；数组节点续 `[`、叶子闭合 `}` | 逐级补全 | `placeholder.ts#suggestPaths` / `insertTextFor` |
| T17 | 状态三态 | 有值 / 取不到 / 引用对象 | 依次 `ok / unresolved / invalid` | 编辑器红黄标记 | `placeholder.ts#placeholderStatusOf` |
| T18 | 数组折叠与模式校验 | AI 清单只含 `贷款[0].*`，AI 返回 `贷款[1].贷款编号` | 清单不含 `[1]`，映射仍被接受 | AI 参数化 | `VariablePath#foldArrays` / `patternsOf`、`NlpParameterizationServiceTest` |

单测入口：

- 后端：`VariablePathTest`、`PlaceholderScannerTest`、`ParameterServiceTest`、`EnvironmentServiceTest`、`CaseExecutionParameterTest`、`NlpParameterizationServiceTest`
- 引擎：`execute-service/test/placeholder.test.ts`
- 前端：`frontend/src/utils/variableTree.test.ts`、`frontend/src/utils/placeholder.test.ts`
