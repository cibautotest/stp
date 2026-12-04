# recorded-script-placeholder-restore Specification

## Purpose
让录制生成的 Playwright 脚本保留用例的参数化能力：把执行时实际使用的参数值还原为占位符，使 CODE 模式在不同环境下同样能使用不同的数据。

## Requirements

### Requirement: 录制时把参数值还原为占位符

执行引擎在为含占位符的用例生成录制脚本时，SHALL 以步骤为单位：取原始（未渲染）步骤文本中出现的占位符作为候选，对该步骤的 `value` / `file` / `semantic` / `comment` 做还原；`locate` 仅用于查定位缓存，SHALL 保持渲染值。还原规则：

1. 字段与候选值**整体完全相等**（trim 后）→ 替换为 `${name}`；
2. 否则把"原文 ↔ 渲染文"逐段对齐（文本段字面相等、占位符段后随其参数值），得到每个占位符在渲染文中的区间；字段在渲染文中出现、且该出现处**完整覆盖**了若干占位符区间时，只把这些区间替换为 `${name}`（子串还原）。
3. 对齐失败、字段在渲染文中找不到出处、或占位符区间只被字段部分覆盖 → 该字段保持字面量。候选参数值为空字符串的 SHALL NOT 参与还原。

#### Scenario: 单参数还原
- **WHEN** 原始步骤 `输入 ${custName}`，本次 `custName = 张三`，录制的动作为 `fill(sel, "张三")`
- **THEN** 脚本中该动作为 `fill(sel, '${custName}')`

#### Scenario: 语义文本中的参数值
- **WHEN** 原始步骤 `输入${paramKey}`（值 `test111`）未命中 plan 缓存，录制为 `@ai` 步骤
- **THEN** 脚本为 `stp.ai(page, '输入${paramKey}')`，不出现 `test111`

#### Scenario: 参数值与固定文本拼接
- **WHEN** 原始步骤 `用例名称输入${paramKey}自动化用例`（值 `test111`），录制值为 `"test111自动化用例"`
- **THEN** 脚本中该值为 `'${paramKey}自动化用例'`

#### Scenario: AI 改写后的值不还原
- **WHEN** 参数 `id = 12`，原始步骤为 `输入 ${id}`，录制的动作参数为 `"order_12_detail"`（渲染文中找不到出处）
- **THEN** 该参数保持 `"order_12_detail"` 不变

#### Scenario: 占位符区间只被部分覆盖
- **WHEN** 原始步骤 `输入${paramKey}`（值 `test111`），录制值为 `"test"`
- **THEN** 该值保持 `"test"`，不产生半截占位符

#### Scenario: 参数值未出现在动作中
- **WHEN** 步骤候选为 `custName = 张三`，但录制的动作值未还原
- **THEN** 该值保持字面量，并记录该步骤参数未能还原的告警日志

#### Scenario: 候选按步骤限定
- **WHEN** 第 1 行含 `${a}`（值 `x`），第 2 行不含占位符且动作参数为 `"x"`
- **THEN** 第 2 行的 `"x"` 不被还原

### Requirement: 目标地址中的参数值还原为占位符

录制脚本的 `stp.goto` 地址 SHALL 在原始 `targetUrl` 与渲染后地址可逐段对齐时输出原始写法（含占位符），否则输出渲染后地址。

#### Scenario: 地址含占位符
- **WHEN** 原始地址 `http://host/order/${paramKey}`（值 `test111`）
- **THEN** 脚本为 `stp.goto(page, 'http://host/order/${paramKey}')`

### Requirement: 还原的占位符以字面量字符串输出

录制脚本中的占位符 SHALL 输出在单引号字符串字面量中，SHALL NOT 出现在模板字符串（反引号）内，以保证脚本在未渲染时不会被当作变量求值。

#### Scenario: 输出形态
- **WHEN** 动作参数被还原为 `custName`
- **THEN** 脚本中对应位置为 `'${custName}'`

### Requirement: 不含占位符的用例录制结果不变

用例不含占位符时，录制脚本 SHALL 与现状逐字节一致。

#### Scenario: 存量用例录制
- **WHEN** 不含占位符的用例以 NLP 模式执行成功
- **THEN** 生成的脚本与变更前相同

### Requirement: CODE 模式按本次参数渲染录制脚本

CODE 模式执行时，录制脚本 SHALL 与其它字段一起在引擎入口渲染，`${name}` 被替换为本次执行解析出的值。

#### Scenario: 跨环境执行录制脚本
- **WHEN** 在 SIT 录制的脚本含 `'${custName}'`，在 UAT（`custName = 李四`）以 CODE 模式执行
- **THEN** 实际输入值为 `李四`
