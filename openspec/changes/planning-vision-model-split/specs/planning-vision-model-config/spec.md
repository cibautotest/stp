## Purpose

让平台 AI 配置（参数设置）以视觉识别模型为优先/基础模型，并可选用执行规划模型覆盖规划槽位：视觉识别模型负责元素定位与视觉识别，执行规划模型负责 Midscene 任务规划；执行规划模型未配置时执行规划使用视觉识别模型。平台随执行请求下发到执行端。

## ADDED Requirements

### Requirement: 视觉识别模型优先且独立保存

`ai_config` SHALL 保存执行规划模型（`exec_base_url / exec_api_key / exec_model_name / exec_model_family`）与视觉识别模型（`vision_base_url / vision_api_key / vision_model_name / vision_model_family`）两组配置；两组互相独立，视觉识别模型可单独配置，不依赖执行规划模型。

#### Scenario: 仅配置视觉识别模型
- **WHEN** 保存时 `visionModelName` 非空且执行规划模型为空
- **THEN** 保存成功，执行时视觉识别模型同时作为执行规划模型使用

#### Scenario: 视觉识别模型保存校验
- **WHEN** 保存时 `visionModelName` 非空
- **THEN** 必须提供 `visionBaseUrl` 与 `visionApiKey`（密钥可沿用旧值），否则返回 400

#### Scenario: 两组都未配置
- **WHEN** 执行规划模型与视觉识别模型都为空
- **THEN** 平台视为未配置模型，执行请求不下发 `executionModel`

### Requirement: 视觉识别模型密钥脱敏与保存语义

`GET /api/platform/config` SHALL 明文返回 `apiKey / execApiKey / visionApiKey` 供配置页复制；保存时空白密钥或旧版脱敏占位 SHALL 沿用库中旧值；`visionModelName` 为 null SHALL 不修改视觉组，为空串 SHALL 清除视觉组四个字段；清空或更新其中一组 SHALL NOT 联动清空另一组。

#### Scenario: 读取配置
- **WHEN** 已配置视觉识别模型
- **THEN** 响应中 `visionApiKey` 为明文原值，其余三项原样返回

#### Scenario: 清除视觉识别模型
- **WHEN** 保存时 `visionModelName` 为空字符串
- **THEN** 四个视觉识别模型字段全部清空，执行规划模型保持不变

#### Scenario: 清空执行规划模型
- **WHEN** 保存时 `execModelName` 为空字符串
- **THEN** 仅清除执行规划模型，视觉识别模型保持不变（之后执行使用视觉识别模型）

### Requirement: 平台按优先级选择并下发执行模型

`ExecuteRequest.executionModel` SHALL 按以下优先级组装并下发：
- 执行规划模型已配置时，基础四项取执行规划模型；否则基础四项取视觉识别模型；
- 已配置视觉识别模型时，一并带出 `visionBaseUrl / visionApiKey / visionModelName / visionModelFamily`；未配置视觉识别模型时不带这四项；
- 两者都未配置时不下发 `executionModel`。

#### Scenario: 仅配置视觉识别模型
- **WHEN** 仅配置视觉识别模型并触发执行
- **THEN** 执行请求的 `executionModel` 基础四项与视觉四项均为视觉识别模型配置

#### Scenario: 仅配置执行规划模型
- **WHEN** 仅配置执行规划模型并触发执行
- **THEN** 执行请求的 `executionModel` 仅含基础四项（执行规划模型）

#### Scenario: 两者都配置
- **WHEN** 同时配置执行规划模型与视觉识别模型并触发执行
- **THEN** 执行请求的 `executionModel` 基础四项为执行规划模型，视觉四项为视觉识别模型

#### Scenario: 平台节点链路
- **WHEN** 平台节点派发执行作业
- **THEN** 视觉识别模型单独配置时同样下发，不因未配置执行规划模型而回退生成模型

### Requirement: 执行端映射到 Midscene 默认/规划槽位与视觉识别槽位

执行引擎 SHALL 将视觉四项在 Base URL 与模型名齐全时映射到 `MIDSCENE_MODEL_*`（Midscene Locate 视觉定位使用的默认槽位）与 `MIDSCENE_INSIGHT_MODEL_*`（aiQuery/aiAssert/aiWaitFor）；执行规划模型（基础四项）在 Base URL 与模型名齐全时只映射到 `MIDSCENE_PLANNING_MODEL_*`。视觉模型未提供/不完整时默认槽位使用基础四项并恢复执行端自身 insight 配置；基础模型不完整时恢复执行端自身 planning 配置（规划回退默认槽位）。平台节点作业容器的环境变量 SHALL 按同一规则注入。

#### Scenario: 同时下发规划模型与视觉模型
- **WHEN** 执行请求带规划模型（基础四项）与视觉模型（视觉四项）
- **THEN** 默认槽位与 insight 槽位写入视觉模型值，planning 槽位写入规划模型值；视觉定位使用视觉模型，任务规划使用规划模型

#### Scenario: 仅下发视觉模型
- **WHEN** 执行请求基础四项与视觉四项均为同一视觉模型
- **THEN** 默认槽位、planning 槽位、insight 槽位均为该视觉模型

#### Scenario: 未下发视觉模型
- **WHEN** 执行请求不带视觉模型字段
- **THEN** 默认槽位与 planning 槽位写入基础四项，insight 槽位恢复执行端自身配置（Midscene 回退默认槽位）

### Requirement: 参数设置页视觉识别模型优先

配置页 SHALL 先展示"视觉识别模型（优先配置）"区块，再展示"执行规划模型（可选）"区块，各含 Base URL、API Key、模型名称、模型家族（可手填），并明示视觉模型可单独配置、执行规划模型留空则沿用视觉识别模型。
