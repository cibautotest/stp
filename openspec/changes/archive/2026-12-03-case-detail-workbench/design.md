# Design: 用例详情工作台

## 总体结构

```
┌ CaseMetaBar（sticky）────────────────────────────────────────────┐
│ ← 用例名 · 项目 · 创建时间 · 最近执行 [成功] 08-24 06:50 👁        │
│                                     [执行方式▾] [执行] [查看缓存] [保存] │
└──────────────────────────────────────────────────────────────────┘
┌ 描述（左，撑满列高）───────────┐┌ 脚本（右，页签切换）──────────┐
│ textarea（原始输入描述）        ││ [YAML 脚本] [Playwright 脚本①] │
│ 6 行 · 138 字符  ✦重新生成脚本  ││ YAML：原始只读 / IDE：高亮诊断 │
└────────────────────────────────┘└────────────────────────────────┘
```

## D1 布局：固定左右两栏，取消左侧信息栏

左栏 `clamp(320px, 36%, 480px)`，右栏自适应；两栏高度锁定 `calc(100vh - 顶栏 - 间距)`，只有栏内滚动。

- 理由：详情页高频动作是“改描述 → 执行 → 看脚本”，信息型字段（项目/创建时间/ID）一次扫读即可，压进顶部条。
- 放弃响应式堆叠：仅在 `< 760px` 退化为上下，避免分屏与窄预览面板下误触发。
- 登录方式与用例 ID 仍保留可见性：登录方式为可点击标签（打开原有登录弹窗），ID 为可复制小字。

## D2 YAML 数据来源与只读展示

优先级：`yamlFlow` → 从 `script` 中 `runYaml(\`...\`)` 提取 → 空态提示。展示使用等宽 `<pre>`，保留原始缩进，不做语法着色与结构化编排。

- 理由：本期目标是“能对照”，可视化编排（原 `YamlEditor`）改造成本高且与 Playwright 面板职责重叠，先下线。
- 代价：YAML 不能手改，需通过“根据描述重新生成脚本”更新；Playwright 面板保持可编辑，作为手工微调入口。
- `YamlEditor` 组件保留不动（`views/create/index.vue` 仍在用）。

## D3 Playwright 面板复用 CodeViewer（CodeMirror 6）

`components/code/CodeViewer.vue` 已具备 CodeMirror 6 + `javascript({ typescript: true })` + oneDark + 只读/可编辑切换。本次只做增强：

- 新增 `lint?: boolean`：挂载 `lintGutter()` 与自定义 linter；
- 新增 `height` 支持 `100%`，配合父容器 flex 自适应，替代固定 420px；
- 保持 `v-model:code` 契约不变，`views/detail` 的录制脚本弹窗等既有用法不受影响。

不引入 Monaco：体积（> 2MB）与构建复杂度不划算，CodeMirror 已能覆盖高亮、行号、诊断、编辑。

## D4 诊断方案：语法错误 + 运行时符号规则

真实 TS 类型检查需要 TypeScript 语言服务（体积与 worker 成本高），本期采用两层轻量诊断：

1. **语法错误**：遍历 `syntaxTree(state)`，把 `isError` 节点转为 `Diagnostic`（由 lezer 解析器提供，真实可靠）；
2. **运行时符号**：`stp.` 调用在录制脚本中由执行机注入，本地未声明，命中则提示“找不到名称 stp（执行机运行时注入）”，并附一条 `newPage()` 未设置 viewport 的提示级建议。

诊断逻辑抽为纯函数 `utils/script-diagnostics.ts`（输入代码文本 → 输出问题列表），便于 Vitest 覆盖；CodeMirror 侧只做“文本 → 诊断对象”的转换与展示。

## D5 执行方式与 `ExecutionMode` 对齐

下拉三项直接映射后端枚举：自然语言执行 `NLP` / YAML 脚本执行 `YAML` / 代码脚本执行 `CODE`，随保存写入 `execution_mode`。`CODE` 在 `scriptStatus !== 'RECORDED'` 时禁用并提示原因。

执行载荷沿用现有入口 `executeCase(id, customYaml?, headless?, executionMode)`：
- `NLP`：不传 YAML，后端按描述执行；
- `YAML`：传当前 YAML 面板内容；
- `CODE`：仅传模式，执行机取已录制脚本。

## D6 执行反馈：轮询状态，不接 SSE

提交后以 3 秒间隔轮询 `GET /platform/execute/{executionId}/status`（最多 100 次，与列表页 `runCaseAsync` 一致），更新顶部状态、耗时、最近执行时间；完成后刷新用例详情以获得 `htmlReportPath`。

不接 SSE 的理由：详情页只关心单条执行的整体状态，SSE 需处理连接生命周期、断线重连、多标签页，成本与收益不匹配。

## D7 缓存弹窗

`GET /platform/cases/{id}/cache` 返回文本，弹窗展示文件路径、大小、更新时间与内容，支持复制。区别于执行引擎磁盘缓存目录 `midscene_run/cache/login_{methodId}.cache.yaml`（登录缓存由执行机回写并回调平台状态）。

## D8 样式：局部令牌，不动全局主题

页面内使用一组 CSS 变量（冷灰 slate 阶 + `#3b82f6` 强调 + 1px 描边 + 字距/字号阶梯），不修改 Element Plus 全局主题与 `assets/styles/variables.scss`，把视觉影响收敛在本页。

## 风险与回滚

- YAML 编辑能力下线是本变更最可能被感知的退步；回滚方式为恢复 `YamlEditor` 至右栏（组件未删除）。
- CodeViewer 增加 lint 后，其他调用方（`views/create`、录制脚本弹窗）默认不开启，行为不变。
