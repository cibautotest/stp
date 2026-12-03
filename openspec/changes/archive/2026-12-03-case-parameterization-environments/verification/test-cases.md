# 验收用例清单：case-parameterization-environments

> 执行方约定：**开发代理**负责单元测试可覆盖的项（后端 JUnit / 引擎与前端 Vitest）与编译检查；**项目负责人**负责端到端项（真实浏览器执行、多环境切换、缓存命中、录制还原）。
> 规格来源：`specs/*/spec.md`；方案：`design.md`。证据：`evidence.md`。

## 一、单元测试（开发代理执行）

后端测试根目录：`backend/platform-service/src/test/java/com/smarttesting/platform/`；引擎测试目录：`execute-service/test/`；前端：`frontend/src/utils/`。

| 编号 | 覆盖点 | 规格 | 代码位置 | 状态 |
|---|---|---|---|---|
| U01 | 占位符扫描：基本占位 / `$${}` 转义不计入 / 非法名不识别 / 多命中 | placeholder-resolution | `util/PlaceholderScannerTest.java` | 通过 |
| U02 | 用例参数校验：合法保存 / 非法名 400 / 重名 400 / `Name`≠`name` | case-parameters | `service/CaseParamValidationTest.java` | 通过 |
| U03 | 解析优先级：覆盖 / 环境 / 默认 / 传空视为未传 / 未声明引用环境变量 / baseUrl 合并 | placeholder-resolution | `service/ParameterServiceTest.java` | 通过 |
| U04 | 来源分析接口：200（按指定环境解析；未指定则不使用环境）/ 400（环境不属于该项目）/ 404（项目不存在，不调用解析） | placeholder-resolution | `controller/EnvironmentApiTest.java`（`Resolve` 嵌套类，3 例）；服务层分支 `service/ParameterServiceTest.java`（`resolveForProject*`） | 通过 |
| U05 | 环境 CRUD：创建 / 重名 400 / key 非法 400 / 删除环境时清空用例 `environment_id` 引用 | test-environments | `service/EnvironmentServiceTest.java`（含 `deleteClearsProjectReference`）；接口层 `controller/EnvironmentApiTest.java`（`Environments`） | 通过 |
| U06 | 设置项目当前环境（**遗留接口**，前端已不再调用）：成功 / 跨项目 400 / 清除成功 / 项目不存在 404 | test-environments | `controller/EnvironmentApiTest.java`（`LastEnvironment`）；校验逻辑 `service/EnvironmentServiceTest.java` | 通过 |
| U07 | 执行请求组装：环境三种来源（请求指定 > 用例字段 > 无环境）/ 请求指定环境不属于用例项目 400 / cacheKey 三种取值 / 分片缓存下发 | test-environments, parameterized-cache | `service/CaseExecutionParameterTest.java` | 通过 |
| U08 | 执行记录快照等于解析值；调试不写记录 | test-environments | `service/CaseExecutionParameterTest.java` | 通过 |
| U09 | 缓存回传：200 / 401 / 404 / 413 / 非法 key 400 / 分片 upsert；用例缓存查询接口 | parameterized-cache | `controller/InternalCacheControllerTest.java`、`controller/TestCaseCacheViewTest.java` | 通过 |
| U10 | NLP 标准化本地降级路径不拆分占位符 | case-parameters | `service/NlpStandardizationPlaceholderTest.java` | 通过 |
| U11 | 报告环境名：列表 / 详情带 `environmentName`，已删除为 null | test-environments | `service/ReportEnvironmentTest.java` | 通过 |
| U12 | 引擎渲染：与 U01/U03 样例逐条对应（转义 / 非法名 / 单遍不递归 / 未解析保留 / 值含 `${}`） | placeholder-resolution | `execute-service/test/placeholder.test.ts`（22 例） | 通过 |
| U13 | worker：未下发 params 时渲染结果与原文一致；登录方式 username 被渲染；缓存 id 分片与上传 URL（带 / 不带 cacheKey）；上传失败只告警 | placeholder-resolution, parameterized-cache | `execute-service/test/worker-placeholder.test.ts`（4 例） | 通过 |
| U14 | 录制反向还原：单参数还原 / 输出为字符串字面量（不落反引号）/ 不做子串替换 / 候选按步骤限定 / 空值不还原 / 未还原 warn / 不含占位符逐字节一致 / YAML 模式还原 | recorded-script-placeholder-restore | `execute-service/test/code-recorder-restore.test.ts`（8 例） | 通过 |
| U15 | 前端占位符工具：转义、三态分类、留空过滤、参数定义校验与规范化往返 | placeholder-editor | `frontend/src/utils/placeholder.test.ts`（8 例） | 通过 |
| U16 | 用例级环境（2026-11-30 调整）：未指定环境不再回退项目当前环境；`resolveForCase` 请求指定 > 用例字段 > 无环境、字段指向已删除环境按无环境；请求环境不存在/跨项目 400；保存用例时环境字段校验（空 → null，非法 400） | test-environments | `service/EnvironmentServiceTest.java`（`resolveNoFallback` / `resolveForCase` / `resolveForCaseRequestedInvalid` / `normalizeCaseEnvironment`） | 通过 |
| U17 | 占位符点击卡片定位：锚点下方 / 右侧贴边左移 / 左侧边距 / 下方不足翻上方 / 上下都不足夹在视口内 / 输入框状态点右对齐 / 不修改入参 | placeholder-editor | `frontend/src/composables/useAnchoredPopover.test.ts`（7 例） | 通过 |
| U18 | 联想补全纯逻辑：光标在未闭合 `${` 内的识别（已闭合 / 转义 / 非法名不触发）；候选过滤排序去重与上限；补全只替换名称片段并补右括号、已有右括号不重复；候选构建（环境变量 `baseUrl` 回退 + 用例参数，同名保留环境变量，未选环境） | placeholder-editor | `frontend/src/utils/placeholder.test.ts`（"占位符联想补全" 9 例） | 通过 |
| U19 | 测试地址格式校验：`http(s)://` 通过；占位符开头（`${baseUrl}`、`${baseUrl}/order?id=${id}`、带首尾空格）通过；空 / 非 http 协议 / 转义 `$${` / 占位符不在开头 / 非法名不通过 | case-parameters | `frontend/src/utils/placeholder.test.ts`（"测试地址格式校验" 3 例） | 通过 |
| U20 | 录制脚本反向还原：整值还原；`@ai` 步骤语义还原（`stp.ai(page, "输入${paramKey}")`）；参数值与固定文本拼接按原文对齐还原子串；同一参数一行两次均还原；占位符区间只被部分覆盖不还原；AI 改写后的值（`order_12_detail`）不还原；候选按步骤限定；空值不参与；未还原时告警；YAML 模式值与 semantic 均还原；`targetUrl` 还原；Worker 透传 `rawTargetUrl`；CODE 模式录制脚本中的 `${name}` 按本次参数值解引用后交给 `CodeRunner` | recorded-script-placeholder-restore | `execute-service/test/code-recorder-restore.test.ts`（13 例）、`test/worker-placeholder.test.ts`（5 例） | 通过（red 5 例失败 → green 18 例通过） |
| U21 | 替换预览分段：原文 / 已替换（带参数名与来源）/ 转义按字面量；相邻占位符各自独立分段；无解析结果时占位符标记未解析；空串 / 无占位符文本；`resolvePreviewText` 单遍不递归 | placeholder-editor | `frontend/src/utils/placeholder.test.ts`（"resolvePreview" 5 例） | 通过（red → green） |

## 二、编译与静态检查（开发代理执行）

| 编号 | 检查项 | 命令 | 状态 |
|---|---|---|---|
| C01 | 后端编译 | `cd backend; mvn -q -pl platform-service -am compile -DskipTests` | 通过（退出码 0） |
| C02 | 后端单测 | `cd backend; mvn -q -pl platform-service -am test` | 通过（首版 118 例；2026-11-30 调整后 121 例，0 失败） |
| C03 | 引擎类型检查 | `cd execute-service; npx tsc` | 通过（退出码 0） |
| C04 | 引擎单测 | `cd execute-service; npx vitest run` | 通过（新增 46 例全通过） |
| C05 | 引擎构建 | `cd execute-service; npm run build` | 通过（退出码 0） |
| C06 | 前端 lint | 改动文件 `read_lints` 零错误 | 通过（22 个文件 0 错误；`vue-tsc` 新增错误 0） |
| C07 | 前端单测 | `cd frontend; npx vitest run` | 通过（首版 26 例；卡片关闭修复后 33 例；联想补全后 42 例；替换预览后 50 例，均 0 失败） |
| C08 | 前端构建 | `cd frontend; npm run build` | 通过（退出码 0） |

> 说明：JDK 11 实际路径为 `C:\Program Files\Java\jdk-11.0.32`（本机无 `D:\jdk-11`）。

## 三、端到端验收（项目负责人执行）

> 前置：MySQL 已执行 `V20261129__add_case_params_and_environments.sql` **与 `V20261130__add_case_environment_id.sql`**（服务器执行前先去 BOM；后者未执行时新版后端查询用例会报列不存在）；平台、引擎、前端均为新版本（三者必须一起升级，否则占位符不会渲染）；项目下已有一个可登录的目标系统与两个环境的数据。
> 入口说明（2026-11-30 调整后）：**执行环境是每个用例自己的字段**，在「创建测试」页和「用例详情」页的"执行环境"下拉里选择，随用例保存后才生效，只对该用例生效；下拉末尾"环境配置"打开悬浮窗；用例管理页与测试计划页**没有**环境下拉；项目设置页有"测试环境"Tab；单条执行（用例列表"执行" / 详情页"执行"）先弹执行确认框（只显示该用例的环境名）。

| 编号 | 步骤 | 输入 | 预期结果 | 规格 | 状态 |
|---|---|---|---|---|---|
| E01 | 在项目设置页"测试环境"Tab 新建 SIT、UAT 两个环境 | SIT `baseUrl=http://test1.sit.com`，UAT `baseUrl=http://test1.uat.com`，变量 `custName` 分别为 `张三` / `李四` | 两个环境出现在列表；重名被拒绝 | test-environments | 待验收 |
| E02 | 在用例详情页"执行环境"下拉选择 UAT 并保存；再打开同项目另一条未设置环境的用例 B 执行 | — | 重新打开用例 A 时下拉为 UAT；用例 B 的执行环境为"不使用环境"，不受 A 影响；用例管理页与测试计划页工具栏没有环境下拉 | test-environments, placeholder-editor | 待验收 |
| E02b | 在详情页下拉选择 SIT 但不点保存，直接点"执行"并在确认框确认 | — | 详情页先自动保存（环境变为 SIT）再执行；确认框显示的环境为 SIT | placeholder-editor | 待验收 |
| E03 | 详情页下拉末尾"环境配置"打开悬浮窗，新增环境 BASE 并修改变量 | — | 当前页面不跳转；下拉立即可见 BASE；编辑器中 `${custName}` 悬停值随用例所选环境变化 | placeholder-editor | 待验收 |
| E04 | 创建参数化用例（创建页「执行环境」选 UAT，「用例参数」面板新增参数） | NLP `打开 ${baseUrl}/order，在客户姓名输入框输入 ${custName}`；声明参数 `custName` 默认值 `王五`；目标地址 `${baseUrl}/order` | 保存成功；编辑器中占位符高亮，悬停显示"李四（环境变量 UAT）"，点击弹出解析链；参数面板中 `${custName}` 为绿、`${baseUrl}` 为蓝"来自环境" | case-parameters, placeholder-editor | 待验收 |
| E05 | 用占位符生成 YAML 并标准化 | 步骤同 E04 | 生成的 YAML 与标准化结果中 `${baseUrl}`、`${custName}` 完整保留 | case-parameters | 待验收 |
| E06 | 执行环境设为 UAT 的用例（E04 已保存），用例列表"执行" | 确认框不改参数值 | 确认框显示"执行环境：UAT"；浏览器打开 `http://test1.uat.com/order`，输入 `李四`；执行记录环境为 UAT，参数快照含 `custName=李四`；报告显示"环境：UAT" | placeholder-resolution, test-environments | 待验收 |
| E07 | 同一用例在确认框把 `custName` 改为 `赵六` 执行 | 覆盖值 `赵六` | 输入 `赵六`，快照 `custName=赵六` | placeholder-editor | 待验收 |
| E08 | 把该用例的执行环境改为 SIT 并保存，执行两次；再改回 UAT 执行 | — | SIT 下输入 `张三`；第二次执行引擎日志显示缓存命中（不走 AI）；改回 UAT 后执行，UAT 的缓存仍命中 | parameterized-cache | 待验收 |
| E08b | 用例不选执行环境（清除下拉并保存）后执行；另一条同项目用例仍设为 UAT | — | 本用例参数取默认值（`custName=王五`），`${baseUrl}` 无来源原样输出或按脚本处理，不报错；另一条用例仍按 UAT 执行 | test-environments | 待验收 |
| E09 | 查看用例缓存弹窗（详情页「查看缓存」） | — | 按 SIT / UAT 两个分片分组展示缓存内容，分组标题带环境名 | parameterized-cache | 待验收 |
| E10 | 在 SIT 以 NLP 模式执行成功后查看录制脚本 | — | 脚本中对应动作的值显示为占位符字面量 `"${custName}"`（由引擎在下次执行时渲染） | recorded-script-placeholder-restore | 待验收 |
| E11 | 切到 UAT 以 CODE 模式执行该用例 | — | 输入 `李四` | recorded-script-placeholder-restore | 待验收 |
| E12 | 登录方式用户名改为 `${adminUser}`，SIT/UAT 分别配置不同账号；用例依次设为 SIT、UAT 各执行一次 | — | 两个环境分别以各自账号登录成功；登录缓存互不覆盖 | placeholder-resolution, parameterized-cache | 待验收 |
| E13 | 用例含无来源占位符 `${nope}` 执行 | — | 确认框提示"未解析占位符：nope"，仍可执行；引擎按原文执行并 warn | placeholder-resolution, placeholder-editor | 待验收 |
| E14 | 存量用例（不含占位符、未设置环境）执行 | — | 请求体、缓存 id、录制脚本与变更前一致；缓存弹窗不出现分片 | parameterized-cache | 待验收 |
| E15 | 执行一个计划（用例 A 设为 UAT、用例 B 未设置环境） | — | 请求体不带环境 ID；A 的执行记录环境为 UAT，B 不使用环境 | test-environments | 待验收 |
| E16 | 插件导出含 `${custName}` 的用例 | — | 用例保存原始占位符、未设置环境，执行时不使用环境；之后在详情页可为它选择环境 | placeholder-editor | 待验收 |
| E17 | 删除被用例 A、C 引用的环境 UAT | — | 列表中消失；用例 A、C 的"执行环境"变为"不使用环境"，之后执行不报错；历史执行记录报告显示"（已删除）" | test-environments | 待验收 |
| E18 | 在创建页 NLP 编辑器点击一个 `${custName}` 打开卡片，再点编辑器内空白处；再打开后滚动页面；再打开后按 Esc | — | 三种操作后卡片都立即消失；卡片显示在被点击的占位符下方（贴边时自动左移/上翻），不被输入框边框裁切 | placeholder-editor | 待验收 |
| E19 | 打开卡片后在卡片内按下鼠标选择文字；在脚本生成对话框里打开卡片后直接关闭对话框；详情页 YAML 页签打开卡片后切到 CODE 页签 | — | 卡片内操作不关闭；关闭对话框 / 切换页签后页面上没有残留卡片 | placeholder-editor | 待验收 |
| E20 | 用例执行环境为 UAT（含 `baseUrl`、`custName`），已声明参数 `orderNo`。在创建页 / 详情页 NLP 编辑器输入 `打开 ${`，再输入 `cus`，按 `Tab`；重复一次按 `Enter`；按 `Esc` 关闭候选 | — | 输入 `${` 后立即弹出 `baseUrl`、`custName`（环境变量 + 取值）、`orderNo`（用例参数 + 默认值）；输入 `cus` 后只剩 `custName`；`Tab` / `Enter` 后文本为 `打开 ${custName}` 且光标在 `}` 后；`Esc` 关闭候选 | placeholder-editor | 待验收 |
| E21 | 在测试地址输入框输入 `${base}`，按 `Enter`；在 YAML 表单的"值"输入框、登录方式"登录地址"输入框重复；在登录密码框输入 `${` | — | 前三处弹出候选并补全为 `${baseUrl}`，光标在括号后，输入框其余内容不变；密码框不弹候选 | placeholder-editor | 待验收 |
| E22 | 已输入 `打开 ${}，后续`，把光标放到两个括号之间接受 `baseUrl`；在转义写法 `$${` 后输入、在已闭合的 `${a}` 之后输入、输入 `${a b` | — | 前者补全为 `打开 ${baseUrl}，后续`（只有一个右括号）；后三者不弹候选 | placeholder-editor | 待验收 |
| E23 | 把用例执行环境从 UAT 改为 SIT；在悬浮窗给当前环境新增变量 `token` 并保存 | — | 候选立即变为 SIT 的变量；保存后候选包含 `token` | placeholder-editor | 待验收 |
| E24 | 用例参数 `paramKey = test111`，NLP 含"输入${paramKey}"与"用例名称输入${paramKey}自动化用例"，测试地址 `${baseUrl}/order/${paramKey}`；重启引擎后以 NLP 模式执行成功，查看详情页 CODE 页签录制脚本；再把 `paramKey` 改为 `test222` 以 CODE 模式执行 | — | 录制脚本含 `"输入${paramKey}"`、`"${paramKey}自动化用例"`、`stp.goto(page, "${baseUrl}/order/${paramKey}")`，全文不含 `test111`；CODE 模式执行时页面实际输入 `test222`（录制脚本由上一次 NLP/YAML 执行成功生成，旧脚本需重新录制一次） | recorded-script-placeholder-restore | 待验收 |
| E25 | 用例详情页点"执行"；用例列表点某行"执行"；分别点详情页顶部与列表的"确认执行" | — | 前两者不出现任何确认框、提示"执行任务已提交"；"确认执行"弹出确认框（环境名 / 未解析提示 / 参数表），取消不执行；详情页描述有未保存改动时确认框按修改后内容解析、确认后先保存再执行 | placeholder-editor | 待验收 |
| E26 | 用例执行环境 SIT 含 `test = 标题名称`；详情页测试描述输入"输入${test}，再输入${nope}，然后$${test}"，测试地址填 `${baseUrl}/order`；点击顶部"执行"旁的"替换预览"按钮 | — | 编辑器下方没有常驻预览；点击后弹出浮窗，"测试描述"块显示"输入标题名称，再输入${nope}，然后${test}"："标题名称"黄色高亮，悬浮显示"由参数 ${test} 替换 · 来源：环境变量 · 值：标题名称"；`${nope}` 黄色虚线框、悬浮提示执行时原样输出；`${test}`（转义）不高亮；"测试地址"块显示 `http://sit.../order`；块头部显示"环境：SIT" | placeholder-editor | 待验收 |
| U22 | 环境变量描述：后端 `normalizeVariableDesc`（对象 / key 合法 / 描述 ≤ 200 / 空值不写入）、创建与更新时写入并在变量删除后清除、更新未传保持原值；前端 `variableRowsOf`（按变量名对齐）、`buildVariablePayload`（输出、全空行跳过、非法名 / 重名 / 描述超长报错） | test-environments | `backend .../EnvironmentServiceTest.java`（"变量描述" 2 例）、`frontend/src/utils/placeholder.test.ts`（"环境变量行" 3 例） | 通过 |
| E27 | 把用例执行环境切到另一个 `test` 取值不同的环境后重新打开浮窗；删掉所有占位符后点"替换预览"；创建页点"有头调试"旁的"替换预览" | — | 浮窗取值随环境刷新；无占位符时浮窗显示"当前内容没有占位符"；创建页浮窗按测试地址 / 测试指令 / YAML 分块 | placeholder-editor | 待验收 |
| E28 | 在环境下拉打开"环境配置"悬浮窗：查看窗口尺寸；选中环境切换"基本信息 / 环境变量"页签；新增两个变量并填写描述（一个留空）后保存，重新打开；填非法变量名后在"基本信息"页签点保存；API 创建 / 更新环境带 `variableDesc` | — | 悬浮窗明显变大（约 1100px 宽）、变量表三列且可滚动；两个页签下都有"保存 / 删除"；保存后描述原样回显、留空的不出现；非法变量名时自动切到"环境变量"页签并提示；API 返回的 `variableDesc` 与提交一致 | test-environments | 待验收 |

### 已知限制（验收时留意）

- **录制脚本只还原在渲染后指令里找得到出处的参数值**：AI 改写过的值（如把"今天"改写成具体日期、把"随机字符串"写成具体值）保持录制时的字面量，仅影响 CODE 模式下该值的环境切换；引擎日志有"未能还原为占位符"告警。**已录制的旧脚本不会自动更新**，需再以 NLP/YAML 模式成功执行一次重新录制。
- 创建页"调试"把表单里选的执行环境与参数默认值一起下发（调试不落库，用例字段尚未生成）。
- **执行时不提供临时切换环境**（2026-11-30 确认）：要让用例换个环境跑，去用例详情页改"执行环境"并保存；执行确认框只显示环境名。
- **项目级"当前环境"已废弃**：`PUT /projects/{id}/last-environment` 接口与 `projects.last_environment_id` 列在后端保留但前端不再调用，归档前决定是否删除。
- **迁移 `V20261130` 必须先执行再启动新版后端**，否则查询 `test_cases` 会报 `environment_id` 列不存在。
- E16 插件端本期不做页面改动（仅验证平台侧对占位符的渲染）。
