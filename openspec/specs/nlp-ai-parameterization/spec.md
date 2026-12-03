# nlp-ai-parameterization Specification

## Purpose
定义用例业务 NLP 的自动参数化能力：以所选环境的环境变量为输入，计算"写死数据 → `${变量名}`"的替换候选（本地精确匹配 + AI 语义补充），经用户逐处确认后同步写回 NLP 与 YAML。

## Requirements

### Requirement: 本地精确匹配

平台 SHALL 在业务 NLP 中查找逐字出现的环境变量值作为候选，规则：以 trim 后的值匹配，ASCII 值长度小于 3、含汉字的值长度小于 2 的不参与；大小写敏感；值首字符为字母、数字或下划线时前一字符不得为字母、数字或下划线，值尾字符为字母、数字或下划线时后一字符不得为字母、数字或下划线；已有 `${name}` 占位符与 `$${name}` 转义 token 区间内 SHALL NOT 产生匹配；同一段文字等于多个变量的值时 SHALL 记为 `disambiguate` 并保留全部候选；不同匹配区间重叠时 SHALL 保留起点最靠前且最长的匹配。`baseUrl` 字段 SHALL 与 `variables.baseUrl` 合并后参与匹配。

#### Scenario: 基本精确匹配
- **WHEN** 环境变量 `custName = 张三`，NLP 为 `在客户姓名框输入 张三 并保存`
- **THEN** 产生候选 `custName`（kind `exact`），片段 `张三`，出现 1 处

#### Scenario: 字母数字边界
- **WHEN** 环境变量 `account = test`，NLP 为 `输入 test111 作为账号，再输入 test`
- **THEN** 仅第二处独立的 `test` 被匹配，`test111` 中的 `test` 不匹配

#### Scenario: 短值不参与
- **WHEN** 环境变量 `age = 25`，NLP 为 `输入年龄 25`
- **THEN** 不产生候选

#### Scenario: 2 字中文值参与
- **WHEN** 环境变量 `custName = 张三`，NLP 为 `输入 张三`
- **THEN** 产生 `custName` 的 `exact` 候选

#### Scenario: 已有占位符不被二次改写
- **WHEN** 环境变量 `custName = name`（示意），NLP 为 `输入 ${custName}`
- **THEN** 不产生候选

#### Scenario: 同值多变量
- **WHEN** 环境变量 `adminUser = zhangsan`、`backupUser = zhangsan`，NLP 为 `输入 zhangsan`
- **THEN** 产生 1 个候选（kind `disambiguate`），`candidates` 为 `["adminUser","backupUser"]`

#### Scenario: 重叠取最长
- **WHEN** 环境变量 `baseUrl = http://a.com`、`homeUrl = http://a.com/home`，NLP 为 `打开 http://a.com/home`
- **THEN** 仅 `homeUrl` 的区间被保留

### Requirement: AI 语义补充

平台 SHALL 在本地精确匹配之后调用 `ai_config` 配置的大模型，输入为变量名、变量描述与 NLP 原文；变量值 SHALL 只对"已精确出现在 NLP 中"的变量附带。大模型 SHALL 只输出"变量 ↔ 原文片段"的映射清单；平台 SHALL 校验每条映射（变量必须存在、片段必须在 NLP 中逐字存在、不得与精确匹配或已有占位符重叠、片段不得恰等于某变量值）后代入，全文 SHALL 由平台拼接。语义映射 SHALL 记为 kind `semantic`。

#### Scenario: 描述性短语映射
- **WHEN** 环境变量 `baseUrl`（描述"测试环境地址"），NLP 为 `打开 测试环境地址 并登录`，AI 返回 `{"variable":"baseUrl","text":"测试环境地址"}`
- **THEN** 产生 kind `semantic` 的候选，片段 `测试环境地址`

#### Scenario: 片段不在原文被丢弃
- **WHEN** AI 返回的 `text` 在 NLP 中不存在
- **THEN** 该映射被丢弃，其它候选不受影响

#### Scenario: 与精确匹配重叠被丢弃
- **WHEN** AI 返回的片段覆盖了某精确匹配区间
- **THEN** 该映射被丢弃，精确匹配保留

#### Scenario: 同值多变量由 AI 选择
- **WHEN** 候选 `["adminUser","backupUser"]` 的区间存在，AI 返回 `disambiguate` 选择 `backupUser`
- **THEN** 候选的 `variable` 为 `backupUser`，`candidates` 仍为两者

#### Scenario: AI 不可用时降级
- **WHEN** 大模型未配置、超时或输出无法解析
- **THEN** 仅返回本地精确匹配候选，响应带 `aiSkipped` 说明原因，接口仍返回 200

### Requirement: 候选提案接口

平台 SHALL 提供 `POST /api/platform/parameterize/propose`：接受 `projectId`（必填）、`environmentId`（必填且须属于该项目）、`nlp`（必填）；返回环境名、候选列表（每个候选含变量名、kind、原文片段、当前值、描述、候选变量列表及每处出现的序号、行号、替换前后对照）与可选的 `aiSkipped`。

#### Scenario: 项目不存在
- **WHEN** `projectId` 不存在
- **THEN** 返回 404

#### Scenario: 环境不属于项目
- **WHEN** `environmentId` 指向其它项目的环境
- **THEN** 返回 400

#### Scenario: 正常提案
- **WHEN** 提交含 `张三` 的 NLP 与 `custName = 张三` 的环境
- **THEN** 返回 200，`items` 含 `custName`，`occurrences[0].after` 为将该处替换为 `${custName}` 后的行文本

### Requirement: 勾选后套用

平台 SHALL 提供 `POST /api/platform/parameterize/apply`：接受 `nlp`、可选 `yamlScript` 与勾选的映射列表，按出现序号只替换被勾选的出现处，返回替换后的 `nlp`、`yaml` 与替换计数；SHALL NOT 调用大模型或访问数据库。YAML 的套用 SHALL 使用同一组映射做字面替换，SHALL NOT 改变 YAML 结构。

#### Scenario: 仅勾选处替换
- **WHEN** NLP 为 `输入 test 再输入 test`，只勾选第 2 处
- **THEN** 返回 `输入 test 再输入 ${account}`

#### Scenario: YAML 同步
- **WHEN** YAML 为 `- aiInput: 账号\n  value: test`，勾选 `account ↔ test`
- **THEN** 返回的 `yaml` 中 `value: ${account}`，`yamlReplaced = 1`

#### Scenario: 变量为嵌套路径
- **WHEN** `selections[].variable` 为 `贷款[0].参贷人[1].手机号码`（中文 key + 数组下标），片段为 `00000000003`
- **THEN** 返回 200，NLP 对应处替换为 `${贷款[0].参贷人[1].手机号码}`；`variable` SHALL 按 `VariablePath` 路径语法校验（允许中文 / 空格 / 数组下标），不得使用标识符正则限制；语法非法时返回 400

#### Scenario: 无勾选逐字节一致
- **WHEN** 勾选列表为空
- **THEN** 返回的 `nlp`、`yaml` 与入参完全相同

### Requirement: 过程流式可见

平台 SHALL 提供 `POST /api/platform/parameterize/stream`（SSE），按阶段推送参数化过程：`exact`（精确匹配候选，SHALL 在本地计算完成后立即推送，不等待大模型）、`variables`（发给大模型的变量清单及是否附带值）、`reasoning`（大模型思考增量）、`ai`（大模型返回的每条映射的校验结论：采纳或丢弃及原因；大模型不可用时携带原因）、`complete`（最终提案，SHALL 与同步接口结果一致）。AI 阶段读超时 SHALL 为 120 秒；连接期间 SHALL 每 10 秒发送心跳。同步接口 `propose` SHALL 保留。

#### Scenario: 事件顺序
- **WHEN** 对含环境变量的用例发起流式提案
- **THEN** 事件依次为 `exact → variables → reasoning… → ai → complete`，且 `exact` 在大模型返回前已到达

#### Scenario: 大模型失败不阻断
- **WHEN** 大模型请求失败
- **THEN** `ai` 事件携带 `error`，`complete` 仍到达且仅含精确匹配候选，`aiSkipped` 非空

#### Scenario: 环境无变量
- **WHEN** 所选环境没有任何变量
- **THEN** 只推送 `exact` 与 `complete`，不调用大模型

### Requirement: 差异确认界面

前端 SHALL 在创建页与用例详情页提供「AI 参数化」按钮，未选择执行环境时禁用并提示；点击后展示差异确认弹窗：按变量分组、每处出现一个勾选框并显示所在行的替换前后对照；`exact` 与 `disambiguate` SHALL 默认勾选，`semantic` SHALL 单独分组、默认不勾选并标注"执行值将变为 {值}"；AI 不可用时 SHALL 以提示条说明仅展示精确匹配结果；取消 SHALL NOT 写入任何内容。

#### Scenario: 应用写回
- **WHEN** 用户勾选若干处并点击应用
- **THEN** 创建页同时更新 NLP 与 YAML 编辑器；详情页更新 NLP 与 YAML 草稿（随保存提交）

#### Scenario: 取消不写入
- **WHEN** 用户关闭弹窗或点击取消
- **THEN** NLP 与 YAML 保持原样

#### Scenario: 等待期间可见可操作
- **WHEN** 精确匹配已到达而大模型仍在思考
- **THEN** 弹窗展示阶段时间线（含"AI 已等待 N 秒"）、发给大模型的变量、实时滚动的思考原文；精确匹配分组已可勾选并可"应用"；底部提供"停止 AI"

#### Scenario: 停止 AI
- **WHEN** 用户点击"停止 AI"或关闭弹窗
- **THEN** 流被中断，已到达的精确匹配结果保留，语义替换视为无

#### Scenario: AI 结果校验结论可见
- **WHEN** 大模型返回的某条映射被校验丢弃
- **THEN** 弹窗列出该条映射及丢弃原因（如"片段不在原文中"）
