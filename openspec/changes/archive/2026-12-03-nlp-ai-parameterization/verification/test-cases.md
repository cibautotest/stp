# 验收用例清单：nlp-ai-parameterization

> 执行方约定：**开发代理**负责单元测试、编译检查与 API 实测；**项目负责人**负责页面端到端（真实大模型、编辑器写回）。
> 规格来源：`specs/nlp-ai-parameterization/spec.md`；方案：`design.md`。证据：`evidence.md`。

## 一、单元测试（开发代理执行）

后端测试根目录：`backend/platform-service/src/test/java/com/smarttesting/platform/`；前端：`frontend/src/utils/`。

| 编号 | 覆盖点 | 规格 | 代码位置 | 状态 |
|---|---|---|---|---|
| U01 | 本地精确匹配：基本 / 字母数字边界 / 长度<3 不参与 / 大小写敏感 / 占位符与转义区域不匹配 / 同值多变量 disambiguate / 重叠取最长 / baseUrl 并入 | 本地精确匹配 | `service/NlpParameterizationServiceTest.java`（`Exact`） | 通过 |
| U02 | AI 结果校验：合法 semantic 保留 / 未知变量丢弃 / 不在原文丢弃 / 与精确重叠丢弃 / 等于变量值丢弃 / disambiguate 选候选 / 非法候选忽略 / 未给出兜底（有描述优先、字母序） | AI 语义补充 | `service/NlpParameterizationServiceTest.java`（`Propose`） | 通过 |
| U03 | AI 降级：未配置 / 调用异常 / 输出不合法 → 仅精确匹配 + `aiSkipped` | AI 语义补充 | `service/NlpParameterizationServiceTest.java`（`Propose`） | 通过 |
| U04 | Prompt 只带已出现的变量值（密码类不进 prompt） | AI 语义补充 | `service/NlpParameterizationServiceTest.java`（`Prompt`） | 通过 |
| U05 | apply：仅勾选处 / 多处 / YAML 同步 / 无勾选逐字节一致 / 序号与 propose 对齐 / semantic 不受边界限制 | 勾选后套用 | `service/NlpParameterizationServiceTest.java`（`Apply`） | 通过 |
| U06 | 接口薄层：propose 404 / 400 / 200 透传；apply 直接透传 | 候选提案接口 | `controller/ParameterizationControllerTest.java` | 通过 |
| U07 | 前端分组纯函数：按变量分组、semantic 排最后、默认勾选 = kind ≠ semantic、aiSkipped 透传 | 差异确认界面 | `frontend/src/utils/parameterize.test.ts` | 通过 |
| U08 | 流式事件顺序 `exact → variables → reasoning → ai`；`variables` 的 valueIncluded 只对已出现的变量为真；AI 失败 `ai` 带 error 且精确匹配保留；无变量不调 AI；校验 trace 每条映射的原因（变量不存在 / 片段不在原文中 / 片段等于变量值 / 与精确匹配重叠 / 候选变量不合法） | 过程流式可见 | `service/NlpParameterizationServiceTest.java`（`Streaming` 4 例） | 通过（red → green） |
| U09 | 流式接口薄层：项目不存在 404；200 + `text/event-stream`，环境非法时不在流外计算候选 | 过程流式可见 | `controller/ParameterizationControllerTest.java`（`Stream` 2 例） | 通过 |
| U10 | 前端过程时间线：刚连上 / 精确匹配已到 AI 思考中（已等待秒数）/ 校验计数 / 失败 error / 停止 skipped / 无变量 skipped；`elapsedSeconds` | 过程流式可见 | `frontend/src/utils/parameterize.test.ts`（4 例） | 通过（red → green） |
| U11 | 变量为嵌套路径（中文 key + 数组下标）：apply 替换为 `${贷款[0].参贷人[1].手机号码}`；Bean Validation 不拦截；路径语法非法时控制器返回 400 且不调用纯函数 | 勾选后套用（变量为嵌套路径） | `service/NlpParameterizationServiceTest.java`（`Apply.nestedPathVariable`）、`controller/ParameterizationControllerTest.java`（`Apply` 3 例） | 通过（red → green，缺陷修复） |

## 二、编译与静态检查（开发代理执行）

| 编号 | 检查项 | 命令 | 状态 |
|---|---|---|---|
| C01 | 后端编译 | `cd backend; mvn -q -pl platform-service -am compile -DskipTests` | 通过 |
| C02 | 后端单测 | `cd backend; mvn -q -pl platform-service -am test` | 通过 |
| C03 | 前端 lint | 改动文件 `read_lints` 零错误 | 通过 |
| C04 | 前端单测 | `cd frontend; npx vitest run` | 通过 |
| C05 | 前端构建 | `cd frontend; npm run build` | 通过 |

## 三、API 实测（开发代理执行）

| 编号 | 步骤 | 预期 | 状态 |
|---|---|---|---|
| A01 | 登录后 `POST /parameterize/propose`，环境含 `custName=张三`，NLP 含 `张三` | 200，`items` 含 `custName`，`aiSkipped` 视 AI 配置而定 | 通过 |
| A02 | `POST /parameterize/apply` 传入 A01 的候选 | 200，`nlp` 中对应处为 `${custName}` | 通过 |
| A03 | `POST /parameterize/propose` 传不存在的项目 / 其它项目的环境 | 404 / 400 | 通过 |
| A04 | `curl -N` 读取 `POST /parameterize/stream`：`started → exact → variables → reasoning×N → ai → complete`，真实模型；时间线与耗时 | 200，事件顺序正确，`ai.verdicts` 与 `complete.items` 一致 | 通过（81 秒，见 evidence 第五节） |
| A05 | `POST /parameterize/apply`，`selections[].variable` 为中文路径（`贷款[0].参贷人[1].手机号码` / `贷款[1].主贷人.证件号码` / `贷款[1].贷款金额`） | 200，`nlpReplaced=3`、`yamlReplaced=2`，替换为 `${贷款[0].参贷人[1].手机号码}` 等 | 通过（2026-12-02，见 evidence 第六节） |
| A06 | `POST /parameterize/apply`，`variable` 语法非法（如 `a[0]b`） | 400，`{"error":"变量路径不合法: …"}` | 通过（控制器单测覆盖，未单独发 HTTP 请求） |

## 四、端到端验收（项目负责人执行）

| 编号 | 步骤 | 输入 | 预期结果 | 规格 | 状态 |
|---|---|---|---|---|---|
| E01 | 创建页未选执行环境，查看「AI 参数化」按钮 | — | 禁用，tooltip 提示先选择环境 | 差异确认界面 | 待验收 |
| E02 | 选环境（含 `custName=张三`、`baseUrl` 描述"测试环境地址"）后点击「AI 参数化」 | NLP `在客户姓名框输入 张三，打开 测试环境地址` | 弹窗分组显示 `custName`（默认勾选）与 `baseUrl`（semantic，默认不勾选，标注执行值） | 本地精确匹配, AI 语义补充 | 待验收 |
| E03 | 只勾选 `custName` 并应用 | — | NLP 中 `张三` → `${custName}`；YAML 编辑器同步；`测试环境地址` 保持原文 | 勾选后套用 | 待验收 |
| E04 | 取消弹窗 | — | NLP 与 YAML 保持原样 | 差异确认界面 | 待验收 |
| E05 | 详情页同样操作并保存 | — | 保存后重新打开，NLP 与 YAML 均含 `${custName}` | 差异确认界面 | 待验收 |
| E06 | 停用 AI 配置后点击按钮 | — | 弹窗过程面板显示 AI 阶段 error 与原因，精确匹配候选仍可用 | AI 语义补充 | 待验收 |
| E07 | 点击「AI 参数化」后观察 | 所选环境有变量、AI 配置为思考型模型 | 立即出现过程面板与精确匹配分组（不转圈）；时间线显示"AI 思考中 · 已等待 N 秒"递增；思考原文实时滚动 | 过程流式可见 | 待验收 |
| E08 | AI 思考期间点"停止 AI，仅用精确匹配" | — | 计时停止、时间线 AI 阶段显示已停止；精确匹配分组保留并可应用；语义替换不出现 | 过程流式可见, 差异确认界面 | 待验收 |
| E09 | 等到 AI 完成 | — | 时间线显示"AI 返回 N 条 / 采纳 a 条 / 丢弃 b 条"；映射校验表列出每条与丢弃原因；语义替换分组追加在末尾且默认不勾选 | 过程流式可见, 差异确认界面 | 待验收 |
| E10 | AI 思考期间直接关闭弹窗 | — | 请求中断（Network 中 stream 请求 canceled），NLP 与 YAML 保持原样 | 过程流式可见 | 待验收 |
