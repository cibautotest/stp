# Spec Delta

## Purpose

插件的工具栏与「批量填写数据」弹窗按使用顺序重新排布，入口名称能说明用途，说明文字不打扰操作，JSON 在保存时自动应用；插件的深度定位默认开启。

## MODIFIED Requirements

### Requirement: 填写本页数据

插件 SHALL 在工具栏第二行提供「批量填写数据」按钮，仅在已登录并选择项目后可用。点击后插件 SHALL 读取当前标签页已填写的表单控件（输入框、多行文本、原生下拉框的已选项、已勾选的复选框与开关、单选组的已选项），并在弹窗中列出字段名、控件类型、取值与变量名。

弹窗顶部 SHALL 以提示条醒目展示「读取当前页面上已填写的输入框、下拉框、勾选项；不需要的字段可删除，取值可修改」。弹窗标题、数据分组、字段名三处 SHALL 各提供一个问号提示，字段名表头 SHALL 只显示「字段名」。

数据分组输入框 SHALL 与「读取本页表单」「添加字段」在同一行，且宽度大于任一按钮。

#### Scenario: 读取当前页面
- **WHEN** 用户在已填写的表单页面点击「批量填写数据」
- **THEN** 弹窗列出页面上已填写的字段及取值，空输入框、搜索框、隐藏域不出现

#### Scenario: 当前标签页不可读取
- **WHEN** 当前标签页不是网页或读取失败
- **THEN** 弹窗提示读取失败并允许手动添加字段

#### Scenario: 侧边栏宽度
- **WHEN** 弹窗所在窗口宽度不超过 660px
- **THEN** 每条字段显示为两行（字段名与控件类型、取值与变量名），各控件不被截断

### Requirement: 编辑页面数据

弹窗内 SHALL 支持修改字段名、控件类型、取值、变量名，删除字段，添加字段；SHALL 提供按「分组 → 变量名 → 取值」组织的 JSON 预览。弹窗 SHALL NOT 提供单独的「应用 JSON」按钮。保存前 SHALL 校验分组名、字段名、变量名合法且变量名不重复。

#### Scenario: 修改 JSON 后保存
- **WHEN** 用户修改 JSON 预览中的取值并点击「保存为填写步骤」
- **THEN** JSON 先应用回字段表再保存，分组与取值按 JSON 保存，未改名的字段保留控件类型

#### Scenario: JSON 有误
- **WHEN** JSON 预览内容不是合法 JSON 且用户点击「保存为填写步骤」
- **THEN** 保存被拦截，弹窗不关闭并提示 JSON 格式有误

#### Scenario: 变量名重复
- **WHEN** 两个字段的变量名相同并保存
- **THEN** 保存被拦截并提示重复的行

## ADDED Requirements

### Requirement: 工具栏布局

工具栏 SHALL 分为两行：第一行显示插件标题、当前用户与「登出」；第二行依次显示「批量填写数据」「清空」「导出步骤」。三个操作按钮 SHALL 使用一致的尺寸与圆角。工具栏 SHALL NOT 提供「随机数」入口。

#### Scenario: 进入就绪状态
- **WHEN** 插件已登录并选择了项目
- **THEN** 第一行右侧显示当前用户与「登出」，第二行显示三个操作按钮

### Requirement: 深度定位默认开启

导出弹窗的「Midscene 深度定位」SHALL 默认勾选，导出请求的 `deepLocate` 默认为 `true`。插件 playground 的「Deep Locate」在用户没有手动设置过时 SHALL 默认开启；用户手动关闭过时 SHALL 保持关闭。

#### Scenario: 导出用例
- **WHEN** 用户未修改「Midscene 深度定位」并导出用例
- **THEN** 请求体的 `deepLocate` 为 `true`

#### Scenario: 首次使用 playground
- **WHEN** 用户从未设置过「Deep Locate」
- **THEN** 菜单里的「Deep Locate」为勾选状态

#### Scenario: 手动关闭过
- **WHEN** 用户此前手动关闭了「Deep Locate」
- **THEN** 菜单里的「Deep Locate」保持未勾选
