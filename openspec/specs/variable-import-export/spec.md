# variable-import-export Specification

## Purpose
TBD - created by archiving change variable-import-export. Update Purpose after archive.

## Requirements

### Requirement: 导入文件格式识别
系统 SHALL 按扩展名自动识别导入文件类型：`.json` 为 JSON、`.xlsx/.xls/.xlsm` 为 Excel、`.csv/.txt/.tsv` 为 CSV；其它类型 SHALL 拒绝并提示。

#### Scenario: 选择 JSON 文件
- **WHEN** 用户选择 `vars.json`
- **THEN** 弹窗进入 JSON 模式，显示叶子数 / 顶层变量 / 校验结果

#### Scenario: 选择未知扩展名
- **WHEN** 用户选择 `vars.png`
- **THEN** 提示“不支持的文件类型”，确认按钮不可用

### Requirement: 表格映射配置
对 Excel / CSV，系统 SHALL 提供“忽略前 N 行”“变量名列”“变量值列”配置，Excel 额外提供 sheet 选择，CSV 额外提供分隔符选择（默认自动探测），并 SHALL 提供文件编码选择（自动 / UTF-8 / GBK，默认自动）。

#### Scenario: 忽略首行
- **WHEN** 表格首行是表头且“忽略前 N 行”为 1
- **THEN** 首行不参与导入，预览中该行置灰

#### Scenario: GBK 编码的 CSV
- **WHEN** 文件由 Excel 另存为 CSV（GBK）且编码为“自动”
- **THEN** 中文正常显示；若出现乱码可手动切换为 GBK 重新解析

### Requirement: 导入前预览与校验
系统 SHALL 在导入前展示预览（最多 200 行，标注总行数）与校验结果；任何一行不合法 SHALL 阻止导入并给出行号与原因。

#### Scenario: 路径与现有结构冲突
- **WHEN** 现有变量中 `贷款` 是数组，导入文件含 `贷款.金额`
- **THEN** 该行标红，提示“贷款 是数组（当前 N 个元素），不能用 .金额 续接；请写 贷款[0].金额”，确认按钮不可用

#### Scenario: 全部合法
- **WHEN** 所有行路径合法且无冲突
- **THEN** 显示“将导入 N 个变量，新增 X、覆盖 Y”，确认按钮可用

### Requirement: 合并方式
系统 SHALL 支持两种导入方式：合并到现有变量（默认）与清空后导入。合并时对象递归合并、数组与标量整体替换，同名路径覆盖。

#### Scenario: 合并保留未涉及的变量
- **WHEN** 现有 `{baseUrl, 贷款:[{编号:'1'}]}`，导入 `{贷款:[{编号:'9'}], 新变量:'x'}`
- **THEN** 结果为 `{baseUrl, 贷款:[{编号:'9'}], 新变量:'x'}`（数组整体替换，`baseUrl` 保留）

### Requirement: 导入结果进入草稿
导入 SHALL 只写入编辑器草稿，不直接落库；用户点击「保存」后才持久化。

#### Scenario: 导入后不保存
- **WHEN** 用户导入成功后关闭环境编辑器且未点保存
- **THEN** 服务端环境变量保持不变

### Requirement: 变量值统一按字符串保存
系统 SHALL 把所有标量叶子值转为字符串保存（`null` → `"null"`），空对象与空数组保持原结构；该规则 SHALL 在列表视图、JSON 视图、导入与后端写库处一致生效。

#### Scenario: JSON 视图写数字
- **WHEN** 用户在 JSON 视图输入 `{"n": 2222, "z": null}` 并保存
- **THEN** 保存结果为 `{"n":"2222","z":"null"}`，编辑器回显格式化后的文本

### Requirement: 导出 CSV 与 JSON
系统 SHALL 支持导出 CSV（两列“变量名,变量值”，UTF-8 带 BOM）与 JSON（格式化）；无变量时导出入口不可用；含空对象/空数组时导出 CSV SHALL 二次确认。

#### Scenario: 导出的 CSV 可直接打开
- **WHEN** 环境含中文变量并导出 CSV
- **THEN** 用 Excel 双击打开中文不乱码

#### Scenario: CSV 无法表达空容器
- **WHEN** 环境含 `{}` 或 `[]` 且用户选择导出 CSV
- **THEN** 弹出提示说明这些节点会丢失，用户确认后才导出

### Requirement: 数组下标基数换算（仅导入期）
表格导入 SHALL 提供「数组下标」选项：从 0 开始（默认）或从 1 开始（自动减 1）；选择 1 起时，导入路径中所有 `[n]` SHALL 换算为 `[n-1]`，出现 `[0]` SHALL 报错阻断并指出行号。系统 SHALL 在打开文件后自动探测疑似 1 起编号并预选该选项（不静默转换），预览区 SHALL 展示换算示例。

#### Scenario: 业务人员按第 1 笔编号
- **WHEN** 文件含 `贷款[1].贷款编号=1212` 且用户选择"从 1 开始"
- **THEN** 导入结果为 `贷款[0].贷款编号=1212`，弹窗提示"文件里的 [1] 会存成 [0]"

#### Scenario: 自动探测
- **WHEN** 文件中所有数组下标都 ≥1 且不含 0，且用户未手动改过该选项
- **THEN** 下拉自动切到"从 1 开始"并提示"检测到 N 个数组从 1 开始编号"

#### Scenario: 1 起模式下出现 [0]
- **WHEN** 选择"从 1 开始"但文件某行是 `贷款[0].贷款编号`
- **THEN** 该行报错"按下标从 1 开始换算时不允许 [0]"，确认按钮不可用

#### Scenario: 混合书写
- **WHEN** 文件里同时存在 `贷款[0].x` 与 `贷记[1].y`
- **THEN** 不自动切到 1 起（保持 0 起），换算后冲突行按行号报错

### Requirement: 运行时下标语义固定为 0 起
存储格式、占位符解析、AI 参数化与既有用例路径 SHALL 保持 0 起；系统 SHALL NOT 提供影响运行时语义的全局基数开关。

#### Scenario: 列表视图手工输入 1 起路径
- **WHEN** 用户在列表视图输入 `贷款[1].贷款编号` 而 `贷款` 为空数组
- **THEN** 提示"数组还是空的（应从 [0] 开始）…；若按 1 开始编号，请整体减 1（导入时可选择"从 1 开始"）"
