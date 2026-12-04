# parameterized-cache Specification

## Purpose
让含占位符的用例与登录方式在不同环境下各自积累 Midscene 缓存，避免环境交替执行时互相覆盖；同时保证不含占位符的存量用例缓存行为完全不变。

## Requirements

### Requirement: 按占位符判定缓存分片

平台 SHALL 在用例的 `nlp / yamlFlow / script / url` 任一字段、或其引用的已启用统一登录的登录方式 `loginUrl / username / password / stepsNlp / yamlScript` 任一字段含有有效占位符时，为本次执行下发缓存分片标识；否则不下发，缓存行为与现状完全一致。转义占位符与名称不合法的 `${...}` SHALL NOT 触发分片。

#### Scenario: 不含占位符
- **WHEN** 用例所有字段均无占位符
- **THEN** 不下发缓存分片标识，缓存 id 与现状相同

#### Scenario: 登录方式含占位符
- **WHEN** 用例本身无占位符，但引用的登录方式 `username = ${adminUser}`
- **THEN** 下发缓存分片标识

#### Scenario: 仅转义
- **WHEN** 用例文本仅含 `$${name}`
- **THEN** 不下发缓存分片标识

### Requirement: 缓存分片标识的取值

有环境时缓存分片标识 SHALL 为 `env_{environmentId}`；含占位符但无环境时 SHALL 为 `base`。

#### Scenario: 有环境
- **WHEN** 含占位符的用例在环境 E 下执行（用例自己的执行环境）
- **THEN** 缓存分片标识为 `env_E`

#### Scenario: 无环境
- **WHEN** 含占位符的用例未设置执行环境（或所设环境已删除）时执行
- **THEN** 缓存分片标识为 `base`

### Requirement: 引擎按分片使用缓存

执行引擎 SHALL 在下发缓存分片标识时，用 `{caseId}__{cacheKey}` 作为用例缓存 id、`login_{loginMethodId}__{cacheKey}` 作为登录缓存 id；未下发时沿用 `caseId` 与 `login_{loginMethodId}`。录制脚本生成 SHALL 读取分片后的缓存文件。

#### Scenario: 两个环境交替执行
- **WHEN** 同一参数化用例先在 SIT 后在 UAT 执行
- **THEN** 两次执行使用不同的缓存 id，SIT 的缓存条目在 UAT 执行后依然存在

#### Scenario: 未分片
- **WHEN** 执行请求不带缓存分片标识
- **THEN** 用例缓存 id 为 `caseId`

### Requirement: 缓存回传按分片落库

`PUT /api/platform/internal/caches/{caseId}` SHALL 接受可选查询参数 `cacheKey`：为空时覆盖写入用例的单一缓存字段（现状）；非空时写入或更新 `(caseId, cacheKey)` 对应的缓存行。平台在下发执行时 SHALL 按本次缓存分片标识读取对应缓存内容下发；分片缓存不存在时不下发缓存内容。

#### Scenario: 回传分片缓存
- **WHEN** 引擎以 `cacheKey=env_E` 回传缓存内容
- **THEN** `(caseId, env_E)` 的缓存行被写入，用例单一缓存字段不变

#### Scenario: 回传无分片
- **WHEN** 引擎回传时不带 `cacheKey`
- **THEN** 用例单一缓存字段被覆盖，`case_caches` 中无新增

#### Scenario: 下发分片缓存
- **WHEN** 含占位符的用例在环境 E 下执行且 `(caseId, env_E)` 已有缓存
- **THEN** 执行请求携带该缓存内容

### Requirement: 用例缓存视图展示分片缓存

用例缓存查看接口 SHALL 在用例存在分片缓存时一并返回各分片及其缓存内容，前端缓存弹窗按分片分组展示。

#### Scenario: 查看多环境缓存
- **WHEN** 用例在 SIT 与 UAT 各有分片缓存
- **THEN** 缓存弹窗分别显示两个分片的缓存内容
