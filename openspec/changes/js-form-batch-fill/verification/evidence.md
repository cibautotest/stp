# Evidence: js-form-batch-fill

日期：2026-12-05（本机 Windows，JDK 11，Chrome）

## 1. 执行引擎

- `npx tsc --noEmit`：退出码 0
- `vitest run`（全量 12 个文件）：**105 通过 / 4 失败**，退出码 1
  - `tests/form-fill.test.ts`：24 / 24 通过（27.9s，其中真实 Chrome 8 例）
  - 失败的 4 例全部在 `tests/logger.test.ts`（`TypeError: DailyLogStream is not a constructor`），本次未改动 logger 及其测试，属于既有失败
  - 其余：`yaml-status` 6、`redact` 5、`placeholder` 25、`runtime-cleanup` 4、`status-error-status` 3、`browser-registry` 4、`yaml-runner` 6、`code-recorder-restore` 13、`dump-collector` 9、`worker-placeholder` 6 全部通过
- 红 → 绿：`tests/form-fill.test.ts` 首次运行 14 通过 / 10 失败（接入未做、单选分组匹配有误），实现与修正后 24 / 24

## 2. 引擎冒烟（直连 `/execute/async`）

方式：用新构建的 `dist` 在 3011 端口临时起一份引擎（不影响 3001 上正在运行的实例），跑完即停。表单页由 `formfill-smoke.cjs` 自带探针服务托管，控件一变化就把表单实际状态回传。完整输出见 `engine-smoke.log`。

| 场景 | HTTP | 执行状态 / 耗时 | 页面实际状态（探针回传，按时间顺序） |
|---|---|---|---|
| S1 NLP 单行五类字段 | 202 | `completed`，1008ms | `张三\|13800138000\|ent\|true\|f` |
| S2 含不存在的字段 | 202 | `failed`，3836ms | `张三\|\|\|false\|`（只有姓名被填） |
| S3 NLP 多行 | 202 | `completed`，807ms | `张三\|\|\|personal\|true\|` |
| S4 YAML 模式 formFill + sleep | 202 | `completed`，918ms | `张三\|13800138000\|ent\|false\|f` |

S2 的错误信息（引擎 `/execute/{id}/status` 返回）：

```
formFill 批量填写：已填写 1 个字段（输入[姓名]），有 1 个字段需要确认后才能继续：
- 输入[不存在的字段]=x：页面上没有找到对应的控件
```

四个场景都没有调用大模型（S1 / S3 / S4 约 1 秒完成；S2 的 3.8 秒是"找不到控件"的等待重试）。

## 3. 后端

- `mvn -q -pl platform-service -am test`：退出码 0；surefire 汇总 **256 例，0 失败，0 错误**（最新报告时间 10:21:53）
  - `NlpOptimizeServiceTest` 27 / 27（红阶段：当时 26 例中 5 例失败，对应 formFill 的新断言）
  - `FormFillInstructionTest` 5 / 5
  - `NlpOptimizeControllerTest` 5 / 5

## 4. 前端

- `vitest run`：14 个文件 **192 例通过**（`stepBubbles.test.ts` 红 → 绿：新增 6 例先失败后通过）
- `vue-tsc --noEmit`：无输出，退出码 0
- `read_lints`（`StepBubbles.vue`、`stepBubbles.ts`、`api/nlp.ts`、`stepBubbles.test.ts` 及引擎改动文件）：0 条
- 创建页实测（开发服务器 3000，`route` 拦截 `/api/platform/nlp/optimize` 返回含 formFill 步骤的模拟响应）：
  - 优化接口调用 1 次，请求体 `nlp` = 输入的原描述
  - 气泡文本：`formFill`、`表单批量填写`、`批量填写：输入[姓名]=张三；选择[用户类型]=${客户.类型}；勾选[协议]`，字段行 `输入 姓名` / `选择 用户类型` / `勾选 协议`，第二步 `aiTap 点击保存按钮`
  - 参数高亮：`${客户.类型}`
  - NLP 编辑器内容 == 气泡合成文本：`true`
  - 页面错误：0
  - 截图：`screenshots/formfill-bubbles.jpg`

## 5. 补充：平台真实接口 + 真实模型（2026-12-05 17:40–18:00，本地 platform / 引擎已重启加载新代码）

- `POST /api/platform/nlp/optimize`，真实模型，输入 `填写姓名张三、用户类型选企业用户、勾选协议\n点击保存`：
  - 第一次：模型返回 `批量填写：输入姓名=张三；选择用户类型=企业用户；勾选协议`（漏方括号）→ 当时的实现判为不合规、回退原步骤（`manual_review`）。据此加了宽松解析 + 程序规范化
  - 加规范化后重跑：`formFill | form | optimized | 批量填写：输入[姓名]=张三；选择[用户类型]=企业用户；勾选[协议] | actions=3`，第二步 `aiTap 点击保存按钮`；后端日志 `formFill 指令已规范化: 批量填写：输入姓名=张三；… -> 批量填写：输入[姓名]=张三；…`
- `POST /api/platform/nlp/optimize`，透传路径（不调用模型）：200，`steps[0]` 为 `formFill / form`，带 `optimizeId`
- 后端全量单测在补充后为 267 例 0 失败（含 `normalizeLenient` 相关 +2 例、规范化服务用例 +1 例；其余增量来自变更 `ai-optimize-adoption`）

### 当时的未取得证据（已由上面第 5 节补齐）

- ~~平台真实接口实测~~ → 已通过
- ~~真实模型自动合并~~ → 已通过（并据此增加规范化）

## 6. P8 多代理复审后的修复与回归（2026-12-05 18:30–19:05）

修复内容见 `tasks.md` 22–24。回归结果：

| 项 | 结果 |
|---|---|
| 引擎 `tsc --noEmit` | 退出码 0 |
| 引擎 `vitest run tests/form-fill.test.ts` | **32 / 32**（真实 Chrome 的 8 个场景全部复跑通过） |
| 引擎全量 `vitest run` | 113 / 117；失败 4 例为既有问题 `tests/logger.test.ts`，与本次无关 |
| 后端 `mvn -q -pl platform-service -am test` | 退出码 0，273 例 0 失败（`FormFillInstructionTest` 7 / 7） |
| 前端 `vitest run` | 207 例通过（`stepBubbles.test.ts` 19 / 19，含新增的「取值含动作返回 null」） |

行为变化（均为收紧，不再猜测）：

- `批量填写：输入[姓名]=张三,输入[手机号]=138` 三端一致判为不合规（之前引擎和后端宽松解析会把逗号后面的内容并进前一个取值或切错）
- `批量填写：勾选同意协议后点击提交按钮` 不再被宽松解析成"勾选「同意协议后点击提交按钮」"，改为保留原步骤并提示
- 取消勾选后页面读不到控件状态时，步骤记为失败而不是成功

引擎冒烟 S1–S4 在修复后的代码上复跑（19:06，`npm run build` 退出码 0 后另起 3011 临时引擎，未动 3001；`node …/formfill-smoke.cjs http://127.0.0.1:3011`）：

```
A  completed  1020ms  page states … → "张三|13800138000|ent|true|f"
B  failed     3821ms  error "formFill 批量填写：已填写 1 个字段（输入[姓名]），有 1 个字段需要确认后才能继续：
                            - 输入[不存在的字段]=x：页面上没有找到对应的控件"      page states … → "张三|||false|"
C  completed   815ms  page states … → "张三||personal|true|"
D  completed   923ms  page states … → "张三|13800138000|ent|false|f"
```

四个场景都没有调用大模型。复跑在平台产生的 4 份测试报告（`reports` id 51–54，`case_id` = `smoke-ff-a…d`）已通过 `DELETE /api/platform/reports/{id}` 删除（均 200），查库确认剩余 0 条。

未取得：执行引擎直连真实模型的成功链路（引擎模型账号 403 额度用尽）；服务器环境部署。

仍然未做：
- 服务器环境部署
