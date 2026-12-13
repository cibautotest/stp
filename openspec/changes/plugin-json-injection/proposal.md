# Proposal: plugin-json-injection

## Why

用户在录制用例时经常要在一个页面上填很多字段。现在的做法是每个字段写一步，取值写死在步骤里，换个环境就得改用例；页面上的数据也没有沉淀到执行环境里。

同时，执行环境里的变量可能来自手工添加、文件导入，今后还会来自插件录制，但界面上看不出每个变量是怎么来的。

本轮把三件事接起来：

1. 录制时由用户主动点「填写本页数据」，插件读取当前页面的表单，用户增删字段、修改取值后保存成一条「批量填写」步骤，取值用 `${分组.变量}` 引用；
2. 导出时把数据传给平台，写入所选执行环境的变量，来源标记为「插件录制」；
3. 执行引擎批量填写时，匹配不到控件的字段（包括需要点开再选的自定义下拉框）回退给 Midscene 视觉操作。

另外按反馈调整了执行确认框：标题更醒目、模块之间留出间距、重规划次数显示默认值（20）供参考。

## What Changes

- **环境变量来源**：环境表新增 `variable_sources` 列（变量路径 → manual / import / plugin），环境编辑器每个变量旁显示来源标签；新增变量接口支持来源参数。
- **插件页面数据**：
  - 插件工具栏新增「填写本页数据」：读取当前标签页的表单，弹窗里可改字段名、控件类型、取值、变量名，可增删字段，可编辑 JSON 预览并应用；
  - 保存后生成一条批量填写步骤（取值为占位符），可重新编辑或删除（删除时步骤一并移除）；
  - 导出弹窗新增「执行环境」下拉；勾选的步骤里有页面数据时必须选择执行环境；
  - `create-and-execute` 请求新增 `midsceneJson`（分组 → 字段 → 取值），响应新增 `pageDataConflicts`。
- **平台**：页面数据写入用例所选执行环境；环境里已有取值的字段保留原值并报告冲突。
- **标准化**：「批量填写：」行在标准化时原样保留，不再被模型拆成多行普通步骤。
- **执行引擎**：批量填写字段匹配不到或填写失败时，回退 Midscene 视觉操作；AI 优化提示词允许把自定义下拉框写进批量填写。
- **执行确认框**：标题加大加粗并带副标题；四个分区之间留间距和分隔线；重规划次数输入框显示「默认 20」并在说明里给出参考。
- **插件**：重规划次数输入框显示「默认 20」。

## Impact

- 后端：`Environment` 实体、`EnvironmentService`（`putVariable` 来源参数、`putPageData`、来源对齐）、`EnvironmentController`、`CreateAndExecuteRequest/Response/Service`、`NlpStandardizationService`、`NlpOptimizeService` 提示词、新增 `util/VariableSources`
- 数据库：`V20261208__environment_variable_sources.sql`（新增列，需在服务器 MySQL 执行）
- 执行引擎：`core/form-fill.ts`（回退与页面桥）、`core/yaml-runner.ts`（传入回退）
- 前端：`EnvironmentEditor.vue`（来源标签与保存）、`types`、`ExecuteConfirmDialog.vue`、`utils/executionOptions.ts`
- 插件：`index.html`（工具栏按钮、页面数据弹窗、导出弹窗的执行环境与页面数据清单）、`scripts/export-test-case.js`、`scripts/auth.js`
- 兼容：`midsceneJson`、`variableSources` 均可选；旧插件不传时行为不变。部署新后端前必须先执行迁移，否则环境查询会报未知列。
