# Proposal: 用例详情页重构为“描述 + 脚本”工作台

## 背景 (Why)

现有详情页（`views/detail/index.vue`）是“左信息栏 8 栅格 + 右编辑器 16 栅格”的两栏结构：左栏 7 行键值对（含用例 ID 等技术信息）长期占用 1/3 屏宽，而 NLP 描述与它生成的 YAML 被分置左右两栏，割裂了“描述 → 脚本 → 执行”这条主链路；顶部 5 个按钮（保存/执行/查看报告/查看缓存/录制脚本）权重相同，主次不分；`executionLogs` 在脚本中维护但模板从未渲染，执行后只有一条 toast，没有任何常驻状态反馈。

同时，Playwright 录制脚本只能通过一个弹窗以只读方式查看，无法对照 YAML 与代码的对应关系，也不具备任何编辑与诊断能力。

## 变更内容 (What Changes)

- **页面结构**：改为固定左右两栏——左侧为“测试描述”（占满列高，可滚动输入），右侧为“脚本”面板，通过页签在 `YAML 脚本` 与 `Playwright 脚本` 之间切换查看。
- **顶部元信息条**：集中展示用例名称（内联编辑）、所属项目、创建时间、最近执行状态与时间；状态旁的“眼睛”按钮跳转最近一次执行的报告。
- **操作区**：右侧为主操作——执行方式下拉（自然语言执行 / YAML 脚本执行 / 代码脚本执行）+ 执行按钮 + 查看缓存 + 保存；执行中显示进度线，执行完成后状态与时间自动刷新。
- **YAML 面板**：展示原始 YAML 文本（等宽、只读），本期不做 TASK/FLOW 可视化编排。
- **Playwright 面板**：IDE 形态——行号、TypeScript 语法高亮、可编辑、诊断提示（语法错误与 `stp` 运行时注入未声明），支持保存脚本、复制、格式化。
- **查看缓存**：由原来的独立弹窗改为顶部按钮触发的缓存查看弹窗，展示缓存文件路径、大小、更新时间与内容。
- **登录方式**：编辑入口收敛到元信息条的登录方式标签，点击打开原有登录方式管理弹窗。

不在范围：YAML 可视化编排（TASK/FLOW 表单）；真实 TypeScript 类型检查（不引入语言服务）；执行日志常驻面板；详情页以外的页面改造。

## Capabilities

### New Capabilities

- `case-detail-page`：用例详情页的信息架构、脚本查看与编辑、执行触发与状态反馈。

## 影响

- **前端**：`views/detail/index.vue` 重写；新增 `components/detail/`（元信息条、脚本面板、缓存弹窗）；`components/code/CodeViewer.vue` 增加诊断与高度自适应能力；新增脚本诊断纯函数与单测。
- **接口**：不新增接口。复用 `GET /platform/cases/{id}`、`PUT /platform/cases/{id}`、`POST /platform/execute/cases/{id}`、`GET /platform/execute/{executionId}/status`、`GET /platform/cases/{id}/cache`、`/platform/login-methods`、`/platform/cases/nlp-to-yaml/stream`。
- **后端 / 执行引擎**：无改动。
- **行为变化**：YAML 不再支持页内可视化编辑，只能通过“根据描述重新生成脚本”更新；Playwright 脚本可直接在页面内编辑并保存（沿用 `PUT /platform/cases/{id}` 的 `script` 字段）。
