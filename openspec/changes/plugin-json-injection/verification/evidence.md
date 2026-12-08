# 验证证据（2026-12-08）

| 项 | 命令 | 结果 |
|---|---|---|
| 后端编译 | `mvn -q -pl platform-service -am compile -DskipTests` | 退出码 0 |
| 后端全量单测 | `mvn -pl platform-service -am test` | 311 例，0 失败，0 错误 |
| 执行引擎类型检查 | `npx tsc --noEmit` | 退出码 0 |
| 执行引擎单测 | `vitest run --exclude tests/logger.test.ts` | 123 例通过（13 个文件） |
| 执行引擎构建 | `npm run build` | 退出码 0 |
| 前端类型检查 | `npx vue-tsc --noEmit` | 退出码 0 |
| 前端单测 | `vitest run` | 234 例通过 |
| 前端 lint | `read_lints`（改动文件） | 0 错误 |
| 插件脚本 | `node --check export-test-case.js` / `auth.js` | 通过 |
| 插件端到端 | `node verification/e2e-plugin.cjs` | 23/23，退出码 0 |
| 平台前端端到端 | `node execution-entry-unify/verification/e2e-browser.cjs` | 49/49 |
| 本地迁移 | `V20261208__environment_variable_sources.sql`（docker 容器 `stp-mysql`） | `environments.variable_sources` 列已存在 |

## 补充：确认框三列对齐（2026-12-08）

按用户标注调整列对齐、字段名字号与参数区标题后复跑：

| 项 | 结果 |
|---|---|
| 前端类型检查 | 退出码 0 |
| 前端 lint（`ExecuteConfirmDialog.vue`） | 0 错误 |
| 平台前端端到端 | 49/49 |
| 截图人工核对 | 三列左对齐；字段名 14px 加粗；参数区无标题，问号在表头 |
| 列位置实测（浏览器量取） | 「定位精度」左边缘 761，参数表第三列左边缘 762；三列宽度各约 243 |

已知问题：`execute-service/tests/logger.test.ts` 4 例失败，报 `DailyLogStream is not a constructor`（`src/utils/logger.ts` 没有导出测试引用的符号）。这两个文件本轮未改动，与本轮无关，未修复。

## 接口实测（本地 platform-service :8081，临时环境与用例测后已删除）

| # | 用例 | 结果 |
|---|---|---|
| B1 | 创建环境并带来源 | 通过：`{"手动变量":"manual","导入变量":"import"}` |
| B2 | 新增变量带 `source: plugin` | 通过：`pluginVar` 来源为 `plugin` |
| B3 | 变量名含空格 | 通过：400 |
| C1 | `create-and-execute` 带 `environmentId`、`midsceneJson` | 通过：201 |
| C2 | 页面数据写入环境 | 通过：`customer_page.手机号 = 13800138000`、`customer_page.客户名称 = 张三` |
| C3 | 首次写入无冲突 | 通过：`pageDataConflicts: []` |
| C4 | 写入字段来源 | 通过：两个字段均为 `plugin`，原有变量来源不变 |
| C5 | 用例步骤 | 通过：`批量填写：输入[客户名称]=${customer_page.客户名称}；输入[手机号]=${customer_page.手机号}` |
| C6 | 再次导入，已有字段 | 通过：`客户名称` 仍为 `张三` |
| C7 | 再次导入，新字段 | 通过：新增 `邮箱 = a@b.com` |
| C8 | 冲突字段 | 通过：`pageDataConflicts: ["customer_page.客户名称"]` |
| C9 | 追加字段来源 | 通过：`plugin` |
| C10 | 带页面数据但未选执行环境 | 通过：400，`页面数据需要写入执行环境，请选择执行环境` |

## 插件端到端

23/23 通过，结果见 `screenshots/results.json`，截图：

- `01-page-data-dialog.png`：「填写本页数据」弹窗（读取到 6 个字段，JSON 预览）
- `02-export-dialog.png`：导出弹窗（执行环境下拉、页面数据清单）
- `03-export-done.png`：导出完成提示（含冲突字段说明）
- `04-env-variable-sources.png`：环境编辑器的来源标签

## 问题修复记录

- 接口实测发现：标准化会把「批量填写：」这一行拆成多行普通步骤。补充 `NlpStandardizationFormFillTest`（先失败）后修复，C5 复测通过。
