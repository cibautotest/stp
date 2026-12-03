# 任务清单：case-detail-workbench

> 进度追踪唯一事实源：实施过程中实时勾选 [x]

## 1. 基础设施

- [x] 1.1 新增 `utils/script-diagnostics.ts`：`analyzeScript(code)` 输出语法错误与 `stp` 运行时符号问题；Vitest 覆盖正常代码无诊断 / `stp` 未声明命中 / 括号未闭合命中 / 字符串与模板字符串不误报
- [x] 1.2 `components/code/CodeViewer.vue` 增加 `lint` 开关（`lintGutter` + linter 接入 `analyzeScript`）、`update:cursor` 事件与 `gotoLine` 方法；既有调用方行为不变

## 2. 页面重构

- [x] 2.1 新增 `components/detail/CaseMetaBar.vue`：名称内联编辑、项目、创建时间、最近执行状态 + 眼睛跳报告、登录方式标签、可复制用例 ID；右侧执行方式下拉、执行、查看缓存、保存
- [x] 2.2 新增 `components/detail/ScriptPanel.vue`：页签切换 YAML（原始只读）/ Playwright（IDE）；Playwright 支持编辑、保存脚本、复制、诊断列表与行定位
- [x] 2.3 新增 `components/detail/CacheDialog.vue`：展示缓存文件名、大小与内容，支持复制
- [x] 2.4 重写 `views/detail/index.vue`：左右两栏布局、描述输入撑满列高、生成脚本（覆盖确认）、执行（三种方式）、执行状态轮询、登录方式弹窗与 AI 生成弹窗保留
- [x] 2.5 移除详情页对 `YamlEditor` 的依赖，`views/create` 不受影响

## 3. 验证与交付

- [x] 3.1 `npm run test`（Vitest）通过：2 个文件 18 项用例全部通过，其中诊断规则 9 项
- [x] 3.2 改动文件类型检查零错误（`vue-tsc --noEmit` 命中 0 条；IDE `read_lints` 有缓存陈旧，不作准）
- [x] 3.3 `npm run build` 退出码 0（36.96s）
- [ ] 3.4 手工验证：登录后进入用例详情 → 页签互斥切换 → Playwright 编辑保存 → 三种执行方式提交 → 状态转为成功 → 眼睛跳报告（需登录环境，交业务侧确认）
- [x] 3.5 验证结论与证据写入 `verification/`
