# Spec Delta

## Purpose

插件录制时收集当前页面的表单数据，导出时写入执行环境，用例步骤按变量引用，不写死取值。

## ADDED Requirements

### Requirement: 填写本页数据

插件 SHALL 在工具栏提供「填写本页数据」按钮，仅在已登录并选择项目后可用。点击后插件 SHALL 读取当前标签页已填写的表单控件（输入框、多行文本、原生下拉框的已选项、已勾选的复选框与开关、单选组的已选项），并在弹窗中列出字段名、控件类型、取值与变量名。

#### Scenario: 读取当前页面
- **WHEN** 用户在已填写的表单页面点击「填写本页数据」
- **THEN** 弹窗列出页面上已填写的字段及取值，空输入框、搜索框、隐藏域不出现

#### Scenario: 当前标签页不可读取
- **WHEN** 当前标签页不是网页或读取失败
- **THEN** 弹窗提示读取失败并允许手动添加字段

### Requirement: 编辑页面数据

弹窗内 SHALL 支持修改字段名、控件类型、取值、变量名，删除字段，添加字段；SHALL 提供按「分组 → 变量名 → 取值」组织的 JSON 预览，用户修改 JSON 后可应用回字段表。保存前 SHALL 校验分组名、字段名、变量名合法且变量名不重复。

#### Scenario: 修改 JSON 后应用
- **WHEN** 用户修改 JSON 预览中的取值并点击「应用 JSON」
- **THEN** 字段表按 JSON 更新，未改名的字段保留控件类型

#### Scenario: 变量名重复
- **WHEN** 两个字段的变量名相同并保存
- **THEN** 保存被拦截并提示重复的行

### Requirement: 保存为填写步骤

保存后插件 SHALL 在步骤日志中生成一条「批量填写：…」步骤，取值写作 `${分组.变量名}`，取值明文 SHALL NOT 出现在步骤里；数据按项目保存，可重新编辑或删除，删除时对应的步骤 SHALL 一并移除。

#### Scenario: 保存
- **WHEN** 用户保存两个字段（客户名称、客户类型）的页面数据，分组为 `customer_page`
- **THEN** 步骤日志出现 `批量填写：输入[客户名称]=${customer_page.客户名称}；选择[客户类型]=${customer_page.客户类型}`

### Requirement: 导出时写入执行环境

导出弹窗 SHALL 提供执行环境下拉（来自平台）。勾选的步骤里含页面数据时 SHALL 必须选择执行环境，否则拦截导出并提示。导出请求 SHALL 携带 `environmentId` 与 `midsceneJson`（分组 → 字段 → 取值）；平台返回冲突字段时 SHALL 在结果提示中列出。

#### Scenario: 未选执行环境
- **WHEN** 勾选的步骤含页面数据且未选执行环境
- **THEN** 导出被拦截并提示选择执行环境

#### Scenario: 导出
- **WHEN** 用户选择执行环境并导出含页面数据的步骤
- **THEN** 请求体包含 `environmentId`、`midsceneJson`，步骤中的取值为占位符

### Requirement: 平台写入页面数据

`create-and-execute` SHALL 在创建用例前把 `midsceneJson` 写入所选执行环境，来源记为「插件录制」；环境里已有取值的字段 SHALL 保留原值并在响应的 `pageDataConflicts` 中返回。带了 `midsceneJson` 但未选执行环境时 SHALL 返回 400。

#### Scenario: 首次写入
- **WHEN** 环境中没有 `customer_page` 分组
- **THEN** 环境里新增 `customer_page` 下的全部字段，来源为「插件录制」

#### Scenario: 再次导入
- **WHEN** 环境里已有 `customer_page.客户名称`
- **THEN** 该字段保留原值，响应的 `pageDataConflicts` 含 `customer_page.客户名称`，新字段照常写入

### Requirement: 标准化保留批量填写步骤

步骤标准化 SHALL 原样保留格式正确的「批量填写：…」行（包括其中的占位符），只标准化其余步骤。

#### Scenario: 混合步骤
- **WHEN** 标准化的输入里夹着一行批量填写步骤
- **THEN** 输出中这一行与输入完全一致，前后两行普通步骤照常标准化

### Requirement: 批量填写的视觉回退

执行引擎做批量填写时，页面上匹配不到控件的字段（包括需要点开再选的自定义下拉框）SHALL 改由 Midscene 视觉操作完成，指令为「在「字段」输入框中输入「值」」或「在「字段」下拉框中选择「值」」；视觉操作成功时该步 SHALL 视为成功，视觉操作也失败时该步 SHALL 失败并说明是哪个字段。

#### Scenario: 自定义下拉框
- **WHEN** 批量填写里的「客户类型」在页面上没有原生下拉框
- **THEN** 引擎执行 Midscene 指令「在「客户类型」下拉框中选择「企业客户」」，成功后该步通过

#### Scenario: 视觉操作失败
- **WHEN** 页面匹配不到字段且 Midscene 操作抛出错误
- **THEN** 该步失败，错误信息列出字段、取值与「Midscene 视觉操作失败」
