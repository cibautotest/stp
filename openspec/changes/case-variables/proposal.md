# Proposal: case-variables

## 为什么改

- 环境变量只能按环境共享，一条用例特有的测试数据（某笔订单号、某个上传文件路径）没有地方放：要么写死在步骤里，要么塞进环境变量表，后者会让环境表越来越大、所有用例都能看到。
- 2026-12-03 上线过扁平的用例参数（`name/defaultValue/desc`），随后按 `case-parameter-removal` 移除。这次以"嵌套 JSON + 复用环境变量全部能力"的形态重新引入，并用 `case.` / `env.` 前缀把两套变量的引用写法区分开。

## 改什么

1. **用例变量**：`test_cases` 新增 `case_variables`（嵌套 JSON，规则、上限与环境变量一致）与 `case_variable_sources`（来源标记）。用例详情页、创建页新增"用例变量"页签（列表 / JSON 双视图、导入、导出），随用例一起保存。
2. **引用写法**：新产生的引用一律带前缀，`${case.A.B.C}` 取用例变量，`${env.A.B.C}` 取用例所选环境的变量。`case`、`env` 成为两套变量的保留顶层名。
3. **存量兼容**：不带前缀的 `${A.B.C}` 只查环境变量（含执行传入覆盖），不回退到用例变量；环境里没有而用例变量里有同名路径时，前端提示可改写为 `${case.A.B.C}`。
4. **解析**：平台把扁平表的键生成为"占位符原文"，执行引擎渲染逻辑不变（仍是字符串查表、单遍、不递归）。登录方式字段里出现的 `${case.` 在下发前转为转义形式，执行时原样输出。
5. **前端**：`${` 联想同时列出两套变量并标注"用例变量 / 环境变量"；全景选择器、来源卡片、替换预览、执行确认框、参数快照均区分来源。
6. **智能参数化**：候选变量名带前缀；同一路径两边都有时不预选，用户不选就不参数化；新变量默认加到用例变量，可切换为加到环境。

## 影响范围

- 数据库：1 个 Flyway 脚本（`test_cases` 加 2 列）。
- 后端：`TestCase` 实体；新增 `util/CaseVariables`；`EnvironmentService`（保留名校验）；`ParameterService`（前缀解析）；`CaseExecutionService`、`DebugExecutionService`；`ParameterController`、`ParameterizationController`、`NlpOptimizeController`（请求增加 `caseVariables`）；`NlpParameterizationService`、`NlpOptimizeService`；`TestCaseService`（引用索引按来源过滤）。
- 前端：`utils/placeholder.ts`、`placeholder-extension.ts`、`VariablePickerDialog`、`PlaceholderPopover`、`PlaceholderInput`、`ExecuteConfirmDialog`、`ResolvedPreview`、两个联想 / 解析 composable、参数化工作台、创建页与详情页（新增用例变量页签）。
- 执行引擎：无改动。

## 不做什么

- 不支持变量值里再引用变量（维持单遍替换）。
- 登录方式字段不允许引用用例变量。
- 不改 Chrome 插件；插件导出的用例没有用例变量。
- 缓存分片仍只按环境划分。
- 不做数据驱动（多行数据集循环执行）。
