# Evidence: ai-optimize-adoption

日期：2026-12-05（本机 Windows，JDK 11，Chrome；本地 platform 已重启加载新代码，MySQL 迁移已执行）

## 1. 数据库迁移

`backend/platform-service/src/main/resources/sql/V20261205__add_nlp_optimize_record.sql` 在本地 docker `stp-mysql` 执行（去 BOM 后 source）：`mysql exit=0`。

## 2. 后端

- `mvn -q -pl platform-service -am test`：退出码 0；surefire **267 例，0 失败，0 错误**
  - `NlpOptimizeStatsServiceTest` 7 / 7（红阶段：编译失败 → 实现后 1 例因测试数据缺 originalNlp 失败 → 修正后通过）
  - `NlpOptimizeControllerTest` 7 / 7

## 3. 前端

- `vitest run`：16 个文件 **206 例通过**（红阶段 `caseStepsStorage` 1 例、`sidebarGroups` 1 例失败，均为实现 / 测试期望修正后通过）
- `vue-tsc --noEmit`：退出码 0，无输出
- `read_lints`（13 个改动文件）：0 条

## 4. 接口实测（真实模型）

请求体用 UTF-8 文件经 `curl --data-binary @file` 发送，经网关 `http://localhost:8080`。

```
POST /api/platform/nlp/optimize
→ 200  optimizeId=2129154354736762882 steps=2
        step0 = formFill | 批量填写：输入[姓名]=张三；选择[用户类型]=企业用户；勾选[协议]

POST /api/platform/nlp/{id}/adoption  {"action":"apply","caseId":"smoke-case-1","finalNlp":"批量填写：输入[姓名]=张三；选择[用户类型]=企业用户；勾选[协议]\n点击【保存】按钮"}
→ 200  {"status":"applied","aiStepCount":2,"adoptedStepCount":1}

POST …/adoption  {"action":"discard"}   （同一 id，已应用）
→ 200  {"status":"applied","aiStepCount":2,"adoptedStepCount":1}      （幂等）

POST …/adoption  {"action":"apply","caseId":"smoke-case-1"}             （缺 finalNlp）
→ 400  {"error":"finalNlp is required when action is apply"}

POST /api/platform/nlp/no-such-id/adoption
→ 400  {"error":"优化记录不存在: no-such-id"}

POST …/adoption  {"action":"delete"}
→ 400

GET /api/platform/nlp/stats?days=30
→ 200  {"windowDays":30,"optimizeCount":2,"appliedCount":1,"discardedCount":0,"applyRate":50.0,
        "aiStepCount":2,"adoptedStepCount":1,"stepAdoptionRate":50.0,"daily":[ … 7 项，12-05: optimize 2 / applied 1 / 50.0 ]}
```

验证中产生的 3 条记录已软删除（`deleted = 1`，表中当时仅这 3 条，均为本次测试数据），清理后 `remaining = 0`。

## 5. 界面实测（真实前后端 + 真实模型）：19 / 19 PASS，页面错误 0

```
PASS home adoption banner :: AI 优化采纳率 | 50.0% | 近 30 天 · 优化 2 次 · 应用 1 次（应用率 50.0%） | 2 | AI 产出步骤 | 1 | 原样采纳步骤 | 2 | 今日优化
PASS home 7-day bars
PASS sidebar has 5 groups :: 工作台,测试资产,结果与分析,工具,设置
PASS sidebar default: only workbench expanded :: ["首页","创建测试"]
PASS sidebar group title 14px :: 14px
PASS sidebar: click group expands it :: ["首页","创建测试","用例管理","测试计划","定时任务"]
PASS sidebar: open groups persist after reload
PASS sidebar: click again collapses :: ["首页","创建测试"]
PASS detail shows bubbles by default :: bubbles=2 methodTags=0
PASS detail: saved case bubbles carry no unknown method tag
PASS detail: has switch-to-text button
PASS detail: text editor shown after switch
PASS detail: bubbles restored
PASS detail: bubble edit updates step text :: 对话框中输入${日期}（已人工修改）
PASS detail optimize request uses edited bubbles :: 对话框中输入${日期}（已人工修改）\n并发送
PASS detail optimize dialog shows bubbles with methods :: bubbles=2 methods=["aiInput","aiTap"]
PASS detail: after apply bubbles carry methods :: ["aiInput","aiTap"]
PASS home banner refreshed after apply :: AI 优化采纳率 | 75.0% | 近 30 天 · 优化 3 次 · 应用 2 次（应用率 66.7%） | 4 | AI 产出步骤 | 3 | 原样采纳步骤 | 3 | 今日优化
```

截图（`screenshots/`）：

| 文件 | 内容 |
|---|---|
| `p9-home-adoption-after.jpg` | 首页顶部采纳率通栏卡片 + 侧边栏分组 |
| `p9-sidebar-groups.jpg` | 侧边栏默认只展开工作台 |
| `p9-detail-bubbles.jpg` | 详情页默认气泡（不标操作类型） |
| `p9-detail-optimize-dialog.jpg` | 详情页 AI 优化弹窗（真实模型结果） |
| `p9-detail-bubbles-applied.jpg` | 应用后气泡带 aiInput / aiTap |

详情页验证未点保存，被测用例 `2128679488178868225` 的落库内容未改动。

## 6. P8 多代理复审后的修复与回归（2026-12-05 18:40–19:05）

三份只读审查（后端 / 执行引擎 / 前端）结论：无架构问题；必须修与建议修项已全部落地（见 `tasks.md` 22 / 23）。

### 6.1 单测与类型检查（修复后）

| 项 | 结果 |
|---|---|
| 后端 `mvn -q -pl platform-service -am test` | 退出码 0，surefire **273 例，0 失败，0 错误** |
| 引擎 `tsc --noEmit` | 退出码 0 |
| 引擎 `vitest run` | 113 / 117 通过；失败 4 例为既有问题 `tests/logger.test.ts`（`DailyLogStream is not a constructor`，与本次无关）；`tests/form-fill.test.ts` 32 / 32 |
| 前端 `vitest run` | 16 个文件 **207 例通过** |
| 前端 `vue-tsc --noEmit` | 退出码 0 |
| `read_lints`（8 个改动文件） | 0 条 |

修复过程中后端 `CaptchaServiceTest.verify_wrongCode` 偶发失败 1 次（随机验证码的既有用例，与本次无关），重跑 3 次均通过。

### 6.2 接口回归（本地 platform，真实模型，直连 8081）

脚本：`verification/adoption-api-check.cjs`（仓库根目录执行 `node openspec/changes/ai-optimize-adoption/verification/adoption-api-check.cjs`），共 16 项，**16 / 16 通过**。

```
POST /api/platform/nlp/optimize  nlp = "【动态】输入短信验证码 1234\n点击登录按钮"  mode=rewrite
→ 200  optimizeId=2129170980123086850
       steps[0].aiProduced=false（透传行）  steps[1].aiProduced=true
POST /api/platform/nlp/{id}/adoption  apply  finalNlp = 原样
→ 200  {"status":"applied","adoptedStepCount":1,"aiStepCount":1}      （分母不含透传行）
POST …/adoption  apply  finalNlp = "完全不同的文本"   （重复上报）
→ 200  {"status":"applied","adoptedStepCount":1,"aiStepCount":1}      （不覆盖）
POST …/adoption  discard
→ 200  {"status":"applied", …}                                          （已处置不回退）
POST /api/platform/nlp/optimize  nlp = "点击登录按钮" → optimizeId=2129170983734382594
POST …/adoption  discard       → 200  {"status":"discarded"}
另一用户（临时 general 账号）对第一条记录上报 apply
→ 400  {"error":"无权上报他人的优化记录"}
未登录上报                       → 403
GET /api/platform/nlp/stats?days=30 → 200  windowDays=30  daily=7  optimize 2 / applied 1 / discarded 1
GET /api/platform/nlp/stats?days=3  → 200  windowDays=3   daily=3
```

查库（`nlp_optimize_record`，最后一轮的两条）：

```
id                   user_id  status     ai_step_count  adopted_step_count  created_at           updated_at
2129170980123086850  1        applied    1              1                   2026-12-05 19:08:14  2026-12-05 19:08:14
2129170983734382594  1        discarded  1              NULL                2026-12-05 19:08:15  2026-12-05 19:08:15
```

**回归中抓到并修复的缺陷**：第一轮回归时接口返回 `status: "apply"` —— 条件更新把动作名直接写进了 `status` 列（应为 `applied` / `discarded`）。原因是单测里 mapper 是 mock 的，看不到真正写入的值。修复后补了断言：检查更新语句的 set 值与 where 条件参数（`getSqlSet()` / `getParamNameValuePairs()`）。

三轮回归共产生 6 条记录（第一轮的 2 条脏记录 + 第二轮 2 条 + 第三轮 2 条），已全部软删除，清理后 `remaining = 0`。第二轮脚本 15 / 16，未通过的一项是脚本自身没解析出 `GET /api/platform/projects` 的列表（返回结构是 `{total, page, size, items}`），修正后第三轮 16 / 16。

脚本每轮会建一个临时 general 用户并在结束时经接口删除；3 个 `p8tmp_*` 用户为逻辑删除（`deleted = 1`，未分配项目），应用内不可见。

### 6.3 界面回归（真实前后端，脚本 11 / 11 PASS，页面错误 0）

脚本：`verification/adoption-ui-check.cjs`（仓库根目录执行，截图写到 `screenshots/`）。

```
PASS home adoption banner renders :: AI 优化采纳率 -- 近 30 天 · 优化 0 次 · 应用 0 次 …
PASS home 7-day bars :: 7
PASS sidebar has 5 group titles, rendered as <li> :: 5 tag=LI
PASS sidebar default: only workbench expanded :: ["首页","创建测试"]
PASS click expands group :: ["首页","创建测试","用例管理","测试计划","定时任务"]
PASS Space key collapses group :: ["首页","创建测试"]
PASS Enter key expands group
PASS open state persists after reload
PASS detail bubbles shown, unknown methods not labelled as AI 操作 :: bubbles=2 aiActTags=0
PASS home banner does not overflow at 1100px :: overflowPx=0
```

同一轮补做的遗留验证（创建 → 详情链路、图标栏）：创建页直接点「创建」→ 自动步骤优化 → 确认 → 详情页气泡带操作类型（截图 `p10-create-bubbles.jpg`、`p10-detail-from-create.jpg`）；侧边栏整体收起后无分组标题、12 个菜单项以图标显示（`p10-sidebar-collapsed.jpg`）。脚本 6 / 7，未通过的一项是执行引擎真实模型链路（见 6.4）。临时用例已删除。

新增截图（`screenshots/`）：`p8-home-banner.jpg`、`p8-home-banner-1100.jpg`、`p8-sidebar-groups.jpg`、`p10-create-bubbles.jpg`、`p10-detail-from-create.jpg`、`p10-sidebar-collapsed.jpg`。

### 6.4 仍未取得的证据

- 执行引擎真实模型成功链路（E21）：直连 `POST :3001/execute/async` 执行时引擎自身的模型账号返回 `403 Free quota exhausted`（与平台 AI 配置相互独立），属环境限制
- 服务器环境（10.3.71.x）的迁移与部署未执行（需用户明确要求）
