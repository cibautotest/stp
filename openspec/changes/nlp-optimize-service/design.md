# Design: nlp-optimize-service

## D1 职责边界：模型只改写步骤，其余由程序保证

**选项**
- A. 让模型同时输出参数化结果、动态标记、质量评分，程序照单全收
- B. 模型只做"步骤拆分与改写"，占位符保护、动态标记、参数化、状态判定全部由程序层保证（**采用**）

**理由**：A 的正确性完全取决于模型，`${}` 被改名、验证码被缓存这类问题无法兜底。B 把可判定的事交给代码：模型输出不可信时按"回退原步骤"处理，而不是整次失败。

程序层保证项：
- **占位符保护**：按原始行比较 `${}` 占位符集合，丢失 / 被改名 / 凭空新增 → 该原始步骤回退为原文并标记 `manual_review`，其它步骤不受影响
- **动态标记**：模型判定的动态内容由程序加 `【动态】` 前缀；已是 `【动态】` 或文件动作（上传 / 断言下载 / 下载）的行不送模型，原样透传
- **操作类型白名单**：只接受 Midscene 1.12.2 支持的 `aiTap / aiInput / aiClearInput / aiKeyboardPress / aiScroll / aiHover / aiDoubleClick / aiRightClick / aiAssert / aiWaitFor / aiAct / sleep`；不在范围的类型回退为 `aiAct` 并标记待确认
- **漏步兜底**：模型没返回的原始行回退为原文并标记 `manual_review`

## D2 两种模式，一套 Prompt

| 入口 | mode | 步骤优化 | 参数化 |
|---|---|---|---|
| 创建页「AI 优化」 | `full` | 是 | 是（复用既有参数化） |
| 创建页「创建」 | `rewrite` | 是 | 否 |
| 详情页「AI 优化」 | `full` | 是 | 是（复用既有参数化） |

模式只决定"是否执行参数化"，Prompt、拆分规则、输出协议完全一致。`mode` 缺省按 `full` 处理。

## D3 参数化：只自动应用精确匹配

`full` 模式在步骤改写完成后调用 `NlpParameterizationService.propose(nlp, 环境变量)`：
- `exact`（变量值与步骤中的字面量完全一致）→ 自动替换为 `${变量路径}`，记入 `appliedParameters`
- `disambiguate` / `semantic`（需要语义判断或多候选）→ 只写入 `suggestions`，不改动步骤
- 替换后行数与步骤数不一致 → 放弃本次替换并给出告警，保证气泡与 `nlp` 文本一一对应
- 未选环境或环境无变量 → 跳过参数化

## D4 状态判定

| 状态 | 触发条件 |
|---|---|
| `optimized` | 无问题，且置信度达标 |
| `needs_confirmation` | 模型给出了 `issues`；操作类型不在白名单；置信度 < 70；信息来源为 `inferred` 且置信度 < 90 |
| `manual_review` | 该步骤回退为原文（占位符丢失 / 空指令 / 漏步） |

`inferred` 且置信度 ≥ 90 保持 `optimized`，与需求文档的输出样例一致（推断信息通过 `informationSource` 字段暴露，由前端做轻提示）。

## D5 失败不降级

模型未配置、请求失败、超时、输出无法解析 → `IllegalStateException` → 接口 503。调用方不得把未优化内容当成功提交。参数非法（空输入、mode 非法、环境不属于项目）→ 400。

## D6 超时

当前配置的模型是思考型（`qwen3.8-omni-flash`），非流式调用要等全部生成完才返回首字节，实测单次 15~50 秒。`ParameterizationAiClient.complete` 原固定 30 秒，首次真实调用即 `Read timed out`。处理：`complete` 增加带 `timeoutMs` 的重载，NLP 优化传 120 秒（与同客户端流式读取超时一致）；原两参方法仍为 30 秒，参数化提案等短输出不受影响。

## D7 创建用例的 `nlpOptimized` 标记

`TestCase.nlpOptimized` 是 `@TableField(exist = false)` 的请求侧字段：
- 创建时为 `true` → 跳过 `NlpStandardizationService.standardize`
- 置空后落库，并以 `@JsonInclude(NON_NULL)` 保证不出现在任何响应里（包括列表 / 详情）
- 更新接口不读取该字段

存量调用方（插件导出 `create-and-execute`、不带标记的创建）行为不变，仍走标准化。

## D8 前端契约（本变更未实现）

`NlpOptimizeResult` 已包含渲染气泡所需的全部字段：`steps[].sequence / operationMethod / operationType / target / instruction / parameters / segments / informationSource / confidence / status / issues / sourceIndex`。`segments` 把指令拆成 `text / parameter / escape` 三类片段，前端据此高亮，不需要自己解析 `${}`。用户编辑气泡后以编辑结果拼成 `nlp` 文本并带 `nlpOptimized=true` 创建。
