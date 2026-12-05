# Proposal: `ui-motion-design-unify`

## 为什么改

- 用户反馈多处界面"没有过渡动画，有点生硬"：侧边栏分组展开 / 收起、用例管理 → 详情页的气泡与文本切换、创建页的新建登录表单、执行日志展开等都是瞬间跳变。
- 现有动效写法不统一：各文件分别写 `0.15s / 0.16s / 0.2s / 0.25s / 0.3s` 与不同缓动；全局只定义了 `fade` / `slide`，`slide-up / slide-down / slide-fade` 无人使用，模板里用到的 `slide-left / slide-right` 反而没有对应样式；没有"减少动态效果"的无障碍处理。
- 用例详情页两个具体问题：描述区底部的字数统计被挤成竖排；「登录方式管理」弹窗标签折行、下拉与表单版式陈旧，与创建页的登录表单不是一套观感。
- 插件（基于 Midscene 官方扩展二开）的定制样式与平台设计语言脱节：主色 `#3388FF`（平台为 `#4d6bfe`）且 4 种蓝并存、约 50 个硬编码颜色、无令牌层、圆角 4 / 6 / 8 / 10px 混用、弹窗出现无动画、深色模式只覆盖了一半元素。

## 改什么

1. **动效基线**：`variables.scss` 新增时长与缓动令牌（fast 150ms / base 200ms / slow 300ms + 标准 / 进入 / 离开三条缓动），Element Plus 自带过渡跟随同一组时长，系统开启"减少动态效果"时归零。`global.scss` 重写过渡类（`fade` / `slide` / `slide-left` / `slide-right` / `zoom` / `list`）并写明使用约定。
2. **补齐过渡**：侧边栏分组、执行日志、详情页气泡 ↔ 文本、步骤气泡列表增删排序、脚本面板标签页、YAML 任务卡片折叠、创建页新建登录 / 目标网址 / 优化结果、执行确认弹窗、定时任务表单、环境编辑器等。
3. **统一登录表单**：字段行样式提到 `global.scss`，创建页「新建登录账号」与详情页「登录方式管理」共用；详情弹窗重排版（标签不再折行、下拉项右侧缓存胶囊、带图标的「新建登录方式」入口、底部按钮顺序）。
4. **详情页描述区**：字数统计横排不压缩，操作按钮整组靠右、窄时整组换行；执行环境提示另起一行。
5. **零散统一**：把已触碰文件里写死的过渡时长换成令牌。
6. **插件**：引入 `--stp-*` 令牌层并对齐平台色板，浅色规则全部改为引用令牌，统一按钮 / 输入框 / 弹窗规格与字体栈，补弹层出现动画与细滚动条，深色模式改为"令牌切换 + 补齐遗漏元素"。

## 补充轮（用户确认"继续"后追加）

首轮交付时列为"不在本次范围"的四项，经用户确认后一并纳入：

7. **路由切换过渡**：`<router-view>` 外包 `<transition name="page" mode="out-in">`，key 由 `route.fullPath` 改为 `route.path`（查询参数变化不再整页重挂载）；删除 `App.vue` 里硬编码 `0.3s` 的旧页面进入动画。
8. **全站硬编码颜色清理**：约 340 处写死颜色迁移到令牌。令牌表扩充三类——状态色 / 分类色的四级衍生（浅底 / 浅底悬停 / 边框 / 深字）、统一的代码区主题 `--code-*`（原先脚本面板、终端、编辑器、缓存查看各用一套深色）、代码高亮语法色 `--code-syn-*`。CodeMirror 编辑器由 One Dark 换成基于令牌的本地主题；图表（canvas 不认 `var()`）通过 `utils/designTokens.ts` 在运行时读取令牌。
9. **插件原生弹窗替换 + 弹窗骨架统一**：3 处原生 `confirm() / alert()` 换成 Promise 化的确认弹窗 / 弹窗内就地报错；5 个弹窗统一为"标题栏（标题 + 关闭）/ 内容 / 底部按钮"骨架；下拉选项与缓存提示里的 emoji 去掉。
10. **插件在真实扩展环境验收**：新增 `verification/plugin-live.cjs`，用完整版 Chromium 加载未打包插件，走通登录 → 选项目 → 导出弹窗 → 随机数 → 清空确认 → 登出确认 → 创建项目失败。

## 影响范围

- 前端：`assets/styles/{variables,global}.scss`、`App.vue`、`components/layout/MainLayout.vue`、`components/common/{StepBubbles,ExecutionTerminal,ExecuteConfirmDialog}.vue`、`components/detail/{ScriptPanel,CaseMetaBar}.vue`、`components/yaml/YamlEditor.vue`、`components/code/{PlaceholderEditor,CodeViewer}.vue`、`components/code/code-theme.ts`（新增）、`components/charts/{LineChart,BarChart,SuccessRateChart}.vue`、`components/env/{EnvironmentEditor,VariableUsageDialog,ImportVariablesDialog,JsonVariableEditor}.vue`、`utils/designTokens.ts`（新增）及单测、`views/{detail,create,schedule-tasks,plans,config,cases,home,reports,login,plugins,project-settings}/index.vue`
- 插件：`测试用例可视化插件-v1.92/index.html`（定制样式 + 弹窗结构）、`scripts/export-test-case.js`（确认弹窗、事件绑定、就地报错）
- 不涉及后端、执行引擎、数据库

## 不在本次范围

- 数据可视化色板：报告页 trace 拓扑的服务分类色、`serviceColors`，以及首页以外的图表系列色中非状态语义的部分，属于"区分数据系列"的调色板，不是界面配色，保持原样。
- `types/index.ts` 的 `STATUS_CONFIG.color`（当前无消费方）保持 Element 默认色值：它是数据常量，写成 `var()` 的话一旦被 canvas 场景消费会失效。
- 服务器部署（前端 dist + 插件目录）需用户明确要求后执行。
