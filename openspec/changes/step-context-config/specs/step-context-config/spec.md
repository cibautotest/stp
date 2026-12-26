## ADDED Requirements

### Requirement: 步骤级补充上下文独立存储与校验

系统 SHALL 在 `test_cases` 提供 `step_contexts` 字段（JSON 稀疏对象 `{"<nlp 非空行 0-based 序号>": "<context>"}`），与业务描述 `nlp` 分离；单步 context ≤ 2000 字符、整体规范 JSON ≤ 20000 字符；键必须是非负整数且小于 `nlp` 非空行数，否则返回 400。

#### Scenario: 创建带上下文的用例
- **WHEN** 请求创建用例，携带合法 `stepContexts`
- **THEN** 服务端 SHALL trim 值、丢弃空值、规范化 JSON 并落库
- **AND** `nlp` 中 SHALL NOT 包含上下文文本

#### Scenario: 非法上下文
- **WHEN** `stepContexts` 非法 JSON、非字符串值、越界键或超长
- **THEN** 创建 / 更新接口 SHALL 返回 400 且不落库

#### Scenario: 更新语义
- **WHEN** `PUT /api/platform/cases/{id}` 显式传 `stepContexts`（含 `{}`）
- **THEN** 服务端 SHALL 校验后整体替换（`{}` 清空）
- **WHEN** 请求仅修改 `nlp` 未传 `stepContexts`
- **THEN** 服务端 SHALL 按行匹配迁移旧上下文（相同行保留、等长替换区间沿用、行数不等区间丢弃）

### Requirement: 上下文在用例编辑链路中保真

#### Scenario: 气泡编辑
- **WHEN** 用户在步骤气泡上新增、删除、拖动步骤或修改指令文本
- **THEN** 步骤的 context SHALL 随步骤移动 / 保留

#### Scenario: 文本编辑与参数化
- **WHEN** 用户直接修改 NLP 文本或采纳智能参数化结果
- **THEN** 步骤 SHALL 按行匹配同步，能对齐的 context SHALL 保留

#### Scenario: AI 标准化
- **WHEN** 创建自动标准化或批量标准化处理带 context 的步骤
- **THEN** 带 context 的行 SHALL 原样保护、不送模型改写
- **AND** 其余块标准化后 SHALL 重算被保护行的步骤序号并保留 context

#### Scenario: NLP 优化应用
- **WHEN** 用户在优化工作台点击应用
- **THEN** 输出步骤 SHALL 按后端 `sourceIndex` 继承对应原步骤 context（拆分多条时每条继承同一 context）
- **AND** 工作台中的 context SHALL 仅只读展示

### Requirement: 上下文参与变量扫描与参数渲染

上下文中的 `${路径}` 占位符 SHALL 计入用例 `variable_refs`；执行请求与调试请求 SHALL 解析上下文中的参数并在引擎入口渲染。

### Requirement: 执行端按模式消费上下文

#### Scenario: NLP 模式
- **WHEN** 平台下发 NLP 模式执行请求且带 `stepContexts`
- **THEN** 执行引擎 SHALL 按 nlp 非空行序号将对应上下文传给 Midscene `aiAct` 的 `context` 选项
- **AND** 动态步骤仍保留 `cacheable: false`
- **AND** YAML / CODE 模式 SHALL NOT 消费 `stepContexts`

#### Scenario: YAML 模式
- **WHEN** 生成 YAML 时请求携带 `stepContexts`
- **THEN** 生成提示词 SHALL 指示模型把对应步骤上下文写入 flow item 的 `context` 字段而不是动作提示词
- **AND** 运行时以 `yamlFlow` 中的 `context` 为准（Midscene 原生透传）

#### Scenario: CODE 模式
- **THEN** 本期 CODE 模式 SHALL NOT 消费 context，录制脚本签名保持不变

### Requirement: 缓存与录制脚本语义

上下文变更 SHALL NOT 主动清空 Midscene 缓存，也 SHALL NOT 将录制脚本置为 STALE；上下文参与 Midscene 缓存键时按 SDK 行为自然失效对应步骤缓存。
