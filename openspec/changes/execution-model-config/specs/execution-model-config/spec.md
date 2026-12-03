## Purpose

让平台的 AI 配置同时覆盖"脚本生成"和"用例执行"两类模型需求：生成模型与执行模型分开配置，执行模型由平台随执行请求下发，不再依赖执行端本地环境变量。

## ADDED Requirements

### Requirement: AI 配置包含可选的执行模型

`ai_config` SHALL 支持一组可空的执行模型字段：地址、密钥、模型名称、模型家族。四个字段全空表示未配置执行模型。

#### Scenario: 未配置执行模型
- **WHEN** 四个执行模型字段均为空
- **THEN** 平台视为未配置，现有生成模型配置不受影响

#### Scenario: 配置不完整
- **WHEN** 保存时填写了执行模型名称，但执行模型密钥既没有新值也没有旧值
- **THEN** 返回 400 并提示缺少执行模型密钥

### Requirement: 执行模型密钥的脱敏与沿用

`GET /api/platform/config` SHALL 对执行模型密钥做与生成模型密钥相同的脱敏；保存时执行模型密钥为 null SHALL 沿用旧值；执行模型名称传空字符串 SHALL 清除整组执行模型字段。

#### Scenario: 读取配置
- **WHEN** 已配置执行模型
- **THEN** 响应中 `execApiKey` 为脱敏值

#### Scenario: 只改模型名
- **WHEN** 保存时 `execApiKey` 为 null
- **THEN** 库中的执行模型密钥保持不变

#### Scenario: 清除执行模型
- **WHEN** 保存时 `execModelName` 为空字符串
- **THEN** 四个执行模型字段全部清空，恢复为未配置

### Requirement: 平台随执行请求下发执行模型

已配置执行模型时，平台 SHALL 在执行请求中带上 `executionModel {baseUrl, apiKey, modelName, modelFamily}`；未配置时 SHALL NOT 带该字段。

#### Scenario: 已配置
- **WHEN** 已配置执行模型并触发执行
- **THEN** 执行请求的 `executionModel` 四个字段与配置一致

#### Scenario: 未配置
- **WHEN** 未配置执行模型并触发执行
- **THEN** 执行请求不含 `executionModel`

### Requirement: 执行端按下发内容应用模型配置

执行引擎 SHALL 在每次执行开始前，把 `executionModel` 映射为 `MIDSCENE_MODEL_BASE_URL / API_KEY / NAME / FAMILY` 写入进程环境变量，对本次执行创建的 Agent 生效；未收到 `executionModel` 时 SHALL NOT 改动这些环境变量。

#### Scenario: 下发了执行模型
- **WHEN** 执行请求带 `executionModel`
- **THEN** 该次执行中 Midscene 使用的模型配置等于下发值

#### Scenario: 未下发
- **WHEN** 执行请求不带 `executionModel`
- **THEN** Midscene 继续使用执行端自身的环境变量

#### Scenario: 请求字段四层同步
- **WHEN** 执行请求带 `executionModel`
- **THEN** 该字段经请求校验、队列任务、编排器、Worker 传到执行入口，全程不丢失

### Requirement: 执行模型家族支持 Midscene 家族标识

AI 配置页的执行模型家族 SHALL 提供 Midscene 常用家族标识的下拉（如 `qwen3-vl`、`qwen-vl`、`doubao-vision`、`ui-tars`、`gemini`、`gpt`、`claude`），并允许手动输入其他值，长度不超过 50 个字符。

#### Scenario: 手填家族
- **WHEN** 用户在下拉中输入下拉里没有的家族标识并保存
- **THEN** 保存成功，下发的 `modelFamily` 等于输入值

### Requirement: 配置页提示执行模型需为视觉模型

AI 配置页的执行模型区块 SHALL 说明"执行模型需支持视觉理解"，并说明留空时不下发。

#### Scenario: 留空保存
- **WHEN** 用户不填执行模型直接保存
- **THEN** 保存成功，执行请求不带 `executionModel`
