# Spec: plan-management

## ADDED Requirements

### Requirement: 测试计划详情页
系统 SHALL 提供独立路由 `/plans/:id` 的测试计划详情页，包含「测试计划概览」与「关联测试用例」两个页签。

#### Scenario: 查看计划概览
- WHEN 用户进入 `/plans/:id`
- THEN 概览页签展示计划名称、描述、创建人、创建时间、更新时间、关联用例数、上次执行成功数/失败数、上次报告链接与执行配置摘要
- AND 无执行记录时显示「暂无执行记录」

#### Scenario: 内联编辑名称与描述
- WHEN 用户在概览页修改计划名称或描述并保存，或在列表页点击名称旁编辑图标改名
- THEN 调用 `PATCH /api/platform/plans/{id}` 更新对应字段并刷新展示
- AND 名称为空时拒绝保存并提示

#### Scenario: 上次执行信息
- WHEN 计划存在最近一次计划报告
- THEN 通过 `test_plans.last_report_id` 关联计划报告展示成功数、失败数与统计状态
- AND 点击报告链接跳转 `/reports/plans?planReportId=<id>` 并自动打开该报告抽屉

### Requirement: 关联用例分页管理
系统 SHALL 在详情页「关联测试用例」页签分页展示已关联用例，并支持继续关联与解除关联。

#### Scenario: 已关联用例筛选与分页
- WHEN 用户选择目录（含子目录）、输入名称关键词或翻页
- THEN 调用 `GET /api/platform/plans/{id}/cases/paged` 返回分页结果
- AND 列表展示用例名称、所属目录、状态、创建时间与移除操作

#### Scenario: 继续关联用例
- WHEN 用户点击「关联用例」并在弹窗中筛选、勾选未关联用例后确认
- THEN 调用 `GET /api/platform/plans/{id}/cases/unassociated` 分页展示项目下未关联用例
- AND 确认后调用现有添加接口批量关联并刷新列表与用例数

#### Scenario: 解除关联
- WHEN 用户点击移除并确认
- THEN 调用 `DELETE /api/platform/plans/{id}/cases/{caseId}` 并刷新列表与用例数

### Requirement: 计划列表精简与执行跳转
系统 SHALL 将计划列表页精简为纯列表，并在执行计划后直接跳转计划报告页。

#### Scenario: 列表页展示
- WHEN 用户进入 `/plans`
- THEN 列表展示计划名称（支持行内改名）、已归档/用例数/已配置执行配置标签与执行/编辑/删除操作
- AND 不展示上次执行结果标签与执行时间、不提供展开用例与执行配置弹窗

#### Scenario: 执行计划
- WHEN 用户点击执行且计划有用例
- THEN 调用执行接口并读取返回的 `planReportId`
- AND 跳转到 `/reports/plans?planReportId=<planReportId>`，不再弹出进度弹窗
- AND 计划报告页自动打开对应报告抽屉，运行中自动轮询刷新直至终态

## MODIFIED Requirements

### Requirement: 计划报告用例报告查看
计划报告详情的用例报告列表「查看报告」SHALL 与用例报告列表功能一致。

#### Scenario: 查看用例报告
- WHEN 用户在计划报告抽屉的用例报告列表点击「查看报告」
- THEN 在当前页打开共享的报告详情抽屉（原生报告/接口记录/根因分析/执行记录）
- AND 不再使用 `window.open` 打开裸 HTML，也不再显示独立的「查看记录」按钮
