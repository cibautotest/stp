# Test Cases: create-page-simplify

## 单元测试（Vitest）

前端全量 12 个文件 144 例通过（本次新增 18 例，均为先写失败测试再实现）。

### `frontend/src/utils/stepBubbles.test.ts`（13 例）

| # | 用例 | 预期 | 方法 |
|---|---|---|---|
| U1 | `${名称}` 识别为参数片段 | 文本 / 参数片段交替，顺序不变 | `tokenizeInstruction > ${名称} 识别为参数片段…` |
| U2 | 转义的 `\${` 不算参数 | 只把 `${a}`、`${b.c}` 识别为参数 | `tokenizeInstruction > 转义的 \\${ 不算参数…` |
| U3 | 无参数文本 | 只有一段文本 | `tokenizeInstruction > 没有参数时只有一段文本` |
| U4 | 参数名支持点路径与中文 | `['客户.姓名', '账号']` | `tokenizeInstruction > 参数名支持点路径与中文` |
| U5 | 【动态】/ [动态] 前缀 | 都判为动态步骤 | `isDynamicInstruction > …` |
| U6 | 一步一行 | 去首尾空白、丢空步骤，换行连接 | `stepsToNlp / nlpToSteps > 一步一行…` |
| U7 | NLP 拆步骤 | 每行一步，`source=manual` | `stepsToNlp / nlpToSteps > 手工输入的 NLP…` |
| U8 | 换行压成空格 | 一步不跨行 | `normalizeInstruction 把换行压成空格…` |
| U9 | 优化结果映射气泡 | 保留方法 / 状态 / 问题 | `resultToSteps > 把优化结果的每个步骤映射为气泡…` |
| U10 | 无结构化步骤兜底 | 按返回的 `nlp` 拆行 | `resultToSteps > 后端没给出结构化步骤时…` |
| U11 | 方法缺失 | 补 `aiAct` | `resultToSteps > 方法缺失时补 aiAct` |
| U12 | 上移 / 下移 | 返回新数组，不改原数组 | `moveStep > 上移 / 下移返回新数组…` |
| U13 | 越界 / 原位移动 | 返回等价数组 | `moveStep > 越界或原位移动返回等价数组` |

### `frontend/src/utils/loginAccount.test.ts`（5 例；修复"替换预览弹窗内容为空"时补的回归测试）

| # | 用例 | 预期 | 方法 |
|---|---|---|---|
| U14 | 哨兵值非空且互不相同 | 两个哨兵值都是非空字符串 | `loginAccount 哨兵值 > 哨兵值都是非空字符串…` |
| U15 | `isNoLoginAccount` | 哨兵值与空值为真；新建项与真实 id 为假 | `… > isNoLoginAccount：…` |
| U16 | `isNewLoginAccount` | 只认新建项 | `… > isNewLoginAccount：只认新建项` |
| U17 | `isSavedAccount` | 只有真实账户 id 为真 | `… > isSavedAccount：只有真实账户 id 为真` |
| U18 | `needsTargetUrl` | 只有"不用登录"为真 | `… > needsTargetUrl：只有"不用登录"时…` |

## 类型与静态检查

| # | 检查 | 结果 |
|---|---|---|
| S1 | `vue-tsc --noEmit` | exit 0 |
| S2 | `read_lints`：`views/create/index.vue`、`components/layout/MainLayout.vue`、`api/nlp.ts`、`utils/stepBubbles.ts` 及测试、`utils/loginAccount.ts` 及测试、`components/common/StepBubbles.vue` | 0 错误 |

## 接口实测（对应规格 7、9）

| # | 请求 | 预期 | 结果 |
|---|---|---|---|
| A1 | `POST /api/platform/nlp/optimize` `mode=full`，NLP 含与环境变量 `订单号` 精确相同的字面量 | 200；`steps[].operationMethod` 有值；`appliedParameters=["订单号"]`；步骤文本中该字面量替换为 `${订单号}` | 通过（E8） |
| A2 | 同上，字面量同时匹配环境地址 `baseUrl` 与用户另建的 `BaseUrl` | 不自动替换，`suggestions` 给出"可能与环境变量 … 相关"的提示 | 通过（符合后端"歧义只给建议"的设计） |
| A3 | 同上，没有可匹配的字面量 | 200；`appliedParameters` 为空，`status=optimized` | 通过 |
| A4 | `POST /api/platform/cases`（带登录账户） | 落库 `nlp` 为确认弹窗内修改后的文本；`login_method_id` / `environment_id` / `directory_id` 正确；`execution_mode=NLP`；`url` 为空 | 通过 |
| A5 | `POST /api/platform/cases`（不用登录） | 落库 `url` 为填写的目标网址，`login_method_id` 为空 | 通过 |

## 端到端（真实后端 + 真实模型；结果见 evidence.md，截图见 `screenshots/`）

| # | 前置 | 步骤 | 预期 | 结果 |
|---|---|---|---|---|
| E1 | 已登录 | 在 `#/create` 直接刷新浏览器 | 头部显示当前项目；目录下拉有数据 | 通过（修复前项目列表为空） |
| E2 | 已登录 | 打开创建页 | 单栏表单；登录账户显示"不用登录（直接打开目标网址）"；出现目标网址字段 | 通过 |
| E3 | 项目下无登录账户 | 账户下拉选"新建登录账号…"，选"本地登录"，填网址 / 账号 / 密码，点"确认保存" | 提示"登录账号已保存"，自动选中"本地 · p4auto" | 通过（`state-01`） |
| E4 | 环境配置了默认登录账户 | 选择该环境 | 账户自动切到默认账户，提示"已带出该环境的默认登录账户，可随时切换"；下拉项带"环境默认""未缓存"标签 | 通过（`state-02`） |
| E5 | 同上 | 切到"不用登录"再切回 | 目标网址字段随之显示 / 隐藏，提示同步 | 通过 |
| E6 | 已填名称 | 目录下拉末尾点"新增目录"，空名称点创建 | 提示"请输入目录名称" | 通过 |
| E7 | 同上 | 输入名称点创建 | 提示"目录已创建"并自动选中 | 通过 |
| E8 | 选了带默认账户的环境，NLP 含 `订单号` 的字面量 | 点"AI 优化" | 加载态显示已等待秒数与"通常需要 1~2 分钟"；返回后 4 个气泡，第 2 步的 `20261204001` 变为高亮的 `${订单号}`，摘要"共 4 步，自动参数化 1 项"，"已参数化 订单号" | 通过（等待 49 秒；`state-03`、`state-05`） |
| E9 | 同上 | 点第 1 步文本改内容；上移第 4 步；添加一步；删除一步 | 气泡顺序与内容随之变化，NLP 文本同步 | 通过（`state-04`） |
| E10 | 气泡已展示 | 点"创建" | 不出现加载态，直接打开"确认创建"弹窗，展示 用例 / 目录 / 环境 / 登录 与可编辑气泡 | 通过（`state-06`） |
| E11 | 同上 | 弹窗内修改第 4 步，点"确认创建" | 提示"测试用例创建成功"；落库 `nlp` 含修改后的第 4 步；表单复位 | 通过（A4） |
| E12 | 新建用例在列表与详情页 | 打开 `#/cases` 与 `#/detail/:id` | 两个页面都能看到新用例；详情页显示登录账户、环境与参数化后的 NLP | 通过（`state-08`） |
| E13 | 不用登录、未填网址 | 填名称 / 目录 / NLP，点"创建" | 立即提示"请输入目标网址，或选择登录账户"，不出现加载态 | 通过 |
| E14 | 同上 | 网址填 `localhost:3000`，点"创建" | 立即提示"目标网址需以 http:// 或 https:// 开头，或以占位符开头…" | 通过 |
| E15 | 同上 | 网址填 `http://localhost:3000/#/login`，点"创建" | 走 `rewrite` 模式（等待 31 秒）后打开确认弹窗；确认后创建成功，落库 `url` 为所填网址 | 通过（A5） |
| E16 | NLP 含 `${baseUrl}` | 不选环境点"替换预览" | 弹窗出现"目标网址"块，标注"未选择环境（占位符执行时原样输出）"，占位符按"未解析"样式显示 | 通过（修复前弹窗内容为空） |
| E17 | 选了环境，NLP 含 `${订单号}` | 点"替换预览" | 弹窗显示"环境：P4验收环境"，`20261204001` 高亮为已替换的值 | 通过（`state-07`） |
| E18 | — | 执行新建的免登录用例（`POST /execute/cases/{id}`） | 引擎完成执行并回写状态 | **未通过（环境原因）**：执行引擎所用模型 `qwen3.8-omni-flash` 免费额度用尽（`403 AllocationQuota.FreeTierOnly`），与本次改动无关 |
| E19 | — | 创建页 6 档分辨率截图并探测溢出 | 1280×720 / 1366×768 / 1440×900 / 1600×900 / 1920×1080 / 2560×1440 均无横向溢出 | 通过（`create_<宽>x<高>.jpg`） |
