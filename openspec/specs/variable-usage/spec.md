# variable-usage Specification

## Purpose
TBD - created by archiving change variable-usage-index. Update Purpose after archive.

## Requirements

### Requirement: 保存用例时记录变量引用
系统 SHALL 在用例创建、编辑、批量标准化、引擎回写脚本时，解析 `nlp`、`yamlFlow`、`script`、`url` 中的 `${路径}`（跳过 `$${...}` 转义），去重后写入 `test_cases.variable_refs`。

#### Scenario: 新建含占位符的用例
- **WHEN** 创建用例，NLP 含 `${贷款[0].贷款编号}`，测试地址含 `${baseUrl}`
- **THEN** 该用例 `variableRefs` 为 `贷款[0].贷款编号` 与 `baseUrl` 两行

#### Scenario: 编辑用例后重算
- **WHEN** 把 NLP 改为只含 `${orderNo}`（地址不变）
- **THEN** `variableRefs` 变为 `orderNo` 与 `baseUrl`，旧引用消失

#### Scenario: 转义不计入
- **WHEN** 文本含 `$${a.b}`（意图输出字面量）
- **THEN** `a.b` 不进入 `variableRefs`

### Requirement: 查询变量引用关系
系统 SHALL 提供按项目查询的接口，返回「变量路径 → 引用它的用例列表（用例 ID、名称、执行模式）」，且 SHALL NOT 扫描用例正文（只读引用列）。

#### Scenario: 查询映射
- **WHEN** 调用 `GET /api/platform/cases/variable-usage?projectId=X`
- **THEN** 返回 `{ usages: { "a.b.c": [{caseId, caseName, executionMode}] }, paths: N }`

### Requirement: 引用与环境无关
变量引用 SHALL 只按叶子路径匹配，与用例绑定哪套环境无关；同名路径在多套环境中显示相同的引用统计。

#### Scenario: 两套环境同名变量
- **WHEN** SIT 与 UAT 都有 `a.b.c`，某用例引用 `${a.b.c}`
- **THEN** 两个环境里的 `a.b.c` 都显示该用例为引用方

### Requirement: 环境编辑器展示引用
环境变量列表视图 SHALL 为每个变量显示引用数并可点击查看明细；JSON 视图 SHALL 提供「变量引用」面板列出当前所有叶子与引用数，点击可查看明细并跳转用例详情。

#### Scenario: 列表视图查看引用
- **WHEN** 用户点击某变量的「3 处」
- **THEN** 弹窗列出 3 个用例（名称 + 执行模式），点击条目在新标签打开用例详情

#### Scenario: 无引用
- **WHEN** 变量没有被任何用例使用
- **THEN** 该行显示「无引用」，点击弹窗提示暂无引用

### Requirement: 存量数据重建
系统 SHALL 提供幂等的重建接口，为历史用例补齐引用索引；环境编辑器在整份映射为空时 SHALL 自动触发一次重建。

#### Scenario: 首次打开历史项目
- **WHEN** 项目里的用例都是本功能上线前创建的
- **THEN** 打开环境编辑器时自动重建并展示引用数；重复调用重建接口返回 `updated: 0`
