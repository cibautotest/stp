# Test Cases: ai-optimize-adoption

## 单元测试（代码位置）

| 模块 | 文件 | 用例数 | 覆盖点 |
|---|---|---|---|
| 后端 | `backend/platform-service/src/test/java/com/smarttesting/platform/service/NlpOptimizeStatsServiceTest.java` | 11 | 采纳步骤比对、应用 / 放弃、幂等、并发条件更新、归属校验、非法输入、统计聚合、空数据、窗口 clamp、只记 AI 产出步骤 |
| 后端 | `.../controller/NlpOptimizeControllerTest.java` | 8 | optimize 登记 `optimizeId`；采纳上报 400；上报带当前用户 id |
| 后端 | `.../service/NlpOptimizeServiceTest.java`（新增断言） | — | `aiProduced`：模型产出 true、透传 / 回退 false |
| 前端 | `frontend/src/utils/caseStepsStorage.test.ts` | 8 | 文本 → 气泡（沿用操作类型 / 不标 / formFill）、会话存取、未标操作类型的行也保存、一致性校验、存储异常 |
| 前端 | `frontend/src/utils/sidebarGroups.test.ts` | 7 | 存储恢复、展开收起、进入页面自动展开、菜单项可见性、仅管理员菜单 |
| 前端 | `frontend/src/utils/stepBubbles.test.ts` | 19 | 含 `nlpToSteps` unlabeled、`parseFormFill` 取值含动作返回 null |

### 后端用例清单（`NlpOptimizeStatsServiceTest`）

| # | 用例 | 预期 |
|---|---|---|
| 1 | 原文本 3 步，最终文本保留 2 步原样、改 1 步、新增 1 步 | 采纳 2 |
| 2 | 同一行出现两次 | 按次数对应 |
| 3 | 最终文本为空 / 原文本为空 | 0 |
| 4 | 上报 apply | status=applied，回填用例、最终文本，adoptedStepCount 由程序算出；更新语句 where 带 `status=shown`、set 的是 `applied` |
| 5 | 上报 discard | status=discarded，adoptedStepCount 为空；set 的是 `discarded` |
| 6 | 已应用的记录再上报 discard | 状态不变，不更新 |
| 7 | 读到 shown 但条件更新影响 0 行（并发） | 返回库里当前状态，不覆盖 |
| 8 | 记录归属人与当前用户不一致 | IllegalArgumentException（无权） |
| 9 | 记录不存在 / 动作为 delete | IllegalArgumentException |
| 10 | 统计：2 applied（4+2 步，3+2 采纳）、1 discarded、1 shown | 优化 4 / 应用 2 / 放弃 1；应用率 50.0%；步骤 6 采纳 5 → 83.3%；daily 7 天 |
| 11 | 无数据 | 比率 null |
| 12 | 窗口 0 / 1000 / 3 | 1 / 365 / daily 3 项 |
| 13 | 登记时结果里混有透传行与回退行 | `aiStepCount` 与 `originalNlp` 只含 AI 产出的步骤 |

## 接口实测（本地 platform，真实模型）

A1–A7 为首轮手工实测；A8–A15 由 `verification/adoption-api-check.cjs` 执行（16 项断言，脚本末尾打印 `OPTIMIZE_IDS` 供清理测试记录）。

| # | 步骤 | 预期 | 结果 |
|---|---|---|---|
| A1 | `POST /api/platform/nlp/optimize`（含多字段表单步骤） | 200，返回 `optimizeId`，formFill 步骤为规范格式 | 通过 |
| A2 | `POST /api/platform/nlp/{id}/adoption` apply：保留第 1 步、替换第 2 步、新增 1 步 | 200 `{status: applied, aiStepCount: 2, adoptedStepCount: 1}` | 通过 |
| A3 | 同一 id 再报 discard | 200，仍为 applied（幂等） | 通过 |
| A4 | apply 不带 finalNlp | 400 `finalNlp is required when action is apply` | 通过 |
| A5 | 不存在的 id | 400 `优化记录不存在` | 通过 |
| A6 | action=delete | 400 | 通过 |
| A7 | `GET /api/platform/nlp/stats?days=30` | 优化 2 / 应用 1 / 应用率 50.0% / 步骤采纳率 50.0% / daily 7 项 | 通过 |
| A8 | optimize 的输入含透传行（`【动态】…`） | 该步 `aiProduced=false`，模型产出的步骤 `true` | 通过（P8） |
| A9 | apply，输入 1 行透传 + 1 行 AI 产出，原样应用 | `aiStepCount=1`（透传行不进分母）、`adoptedStepCount=1` | 通过（P8） |
| A10 | 已应用后再 apply（不同文本）/ discard | 仍为 applied，`adoptedStepCount` 不变 | 通过（P8） |
| A11 | discard 一条 shown 记录 | `status=discarded`，库里 `adopted_step_count` 为 NULL | 通过（P8） |
| A12 | 另一用户上报我的记录 | 400 `无权上报他人的优化记录` | 通过（P8） |
| A13 | 未登录上报 | 403 | 通过（P8） |
| A14 | `GET /stats?days=3` | `windowDays=3`，daily 3 项 | 通过（P8） |
| A15 | 查库 | `user_id`、`created_at`、`updated_at` 均已写入 | 通过（P8） |

## 界面实测（真实前后端 + 真实模型，脚本 19 项）

| # | 步骤 | 预期 |
|---|---|---|
| U1 | 首页 | 顶部通栏卡片显示"AI 优化采纳率"、近 30 天优化 / 应用次数、应用率、步骤数、今日优化、7 根日柱 |
| U2 | 侧边栏首次进入 | 5 个分组标题；只见"首页、创建测试"两个菜单项；标题 14px |
| U3 | 点"测试资产" | 展开出用例管理 / 测试计划 / 定时任务 |
| U4 | 刷新页面 | 展开状态保留 |
| U5 | 再点"测试资产" | 收起 |
| U6 | 打开用例详情 | 描述区默认是气泡；已落库用例不显示操作类型标签；有"切换为文本编辑" |
| U7 | 切到文本编辑再切回 | 文本编辑器出现 / 消失，气泡数量不变 |
| U8 | 点第一个气泡改文字 | 步骤文本更新 |
| U9 | 点「AI 优化」 | 请求体 nlp 含刚才的修改 |
| U10 | 弹窗结果 | 气泡带操作类型（aiInput / aiTap） |
| U11 | 点「应用到测试描述」 | 详情页气泡带操作类型 |
| U12 | 回首页 | 采纳率数字随本次应用变化 |
| U13 | 全程 | 浏览器无页面错误 |
| U14 | 创建页输入描述 → 点「创建」→ 确认 | 自动步骤优化后弹出气泡；创建成功 | 通过（P8） |
| U15 | 创建后进入详情 | 气泡带操作类型 | 通过（P8） |
| U16 | 侧边栏整体收起 | 无分组标题，12 个菜单项以图标显示 | 通过（P8） |
| U17 | 分组标题的标签名 | `<li>`（位于 `el-menu` 的 `<ul>` 内） | 通过（P8） |
| U18 | 分组标题获得焦点后按空格 / 回车 | 收起 / 展开 | 通过（P8） |
| U19 | 刷新页面 | 展开状态保留 | 通过（P8） |
| U20 | 窗口宽 1100 的首页 | 采纳率卡片换行，不溢出 | 通过（P8） |
| U21 | 已落库用例的详情气泡 | 不出现「AI 操作」这种猜测的操作类型标签 | 通过（P8） |
