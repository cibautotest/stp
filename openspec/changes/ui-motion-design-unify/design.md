# Design: `ui-motion-design-unify`

## 1. 动效令牌（`frontend/src/assets/styles/variables.scss`）

```scss
--duration-fast: 150ms;   // 颜色 / 边框 / 阴影等状态变化
--duration-base: 200ms;   // 淡入淡出、轻位移
--duration-slow: 300ms;   // 展开 / 收起
--ease-standard: cubic-bezier(0.4, 0, 0.2, 1);
--ease-enter:   cubic-bezier(0, 0, 0.2, 1);   // 进入：快进慢停
--ease-leave:   cubic-bezier(0.4, 0, 1, 1);   // 离开：慢起快走
--el-transition-duration: 300ms;  --el-transition-duration-fast: 200ms;
```

- **为什么离开比进入短**：离开用 `fast`、进入用 `base`，切换时不拖沓；这是 Element / Material 等主流体系的通行做法。
- **为什么只定义三档**：三档足以覆盖"状态变化 / 显隐 / 展开"三类场景，档位越少越容易被一致使用。
- **`prefers-reduced-motion`**：在同一文件末尾的媒体查询里把时长令牌置为 `1ms`，所有引用令牌的过渡自动归零，无需逐处处理。
- 原有 `--transition-base` 保留，避免影响已有引用。

## 2. 全局过渡类（`global.scss`）

| name | 用途 | 实现 |
|---|---|---|
| `fade` | 同一位置的显隐 | opacity |
| `slide` | 层级返回 / 前进 | opacity + 8px 横向位移 |
| `slide-left`（进入）/ `slide-right`（离开） | 标签页切换（进入与离开是两个元素） | 同上，方向相反 |
| `zoom` | 弹层、浮层 | opacity + `scale(0.97)` |
| `list` | `<TransitionGroup>`：新增 / 删除 / 移动补位 | opacity + 6px 纵向位移，`list-leave-active` 脱离文档流 |
| `page` | 路由切换（`mode="out-in"`） | 离开只做快速淡出；进入淡入 + 6px 上浮 |

- 删除了零引用的 `slide-up / slide-down / slide-fade`，补上了模板里已在用但没有样式的 `slide-left / slide-right`。
- **容器需 `position: relative`**：`list-leave-active` 用绝对定位让其余项平滑补位，StepBubbles 已加。
- **展开 / 收起统一用 `<el-collapse-transition>`**：Element Plus 自带，按 `max-height` 过渡，时长取 `--el-transition-duration`（= slow）。被包裹的元素如果有外边距，收起时高度无法归零，改用内边距（如创建页的目标网址项）。

## 3. 关键实现决策

### 侧边栏分组（`MainLayout.vue`）

- 分组内容包进 `<el-collapse-transition><div v-show>`，展开 / 收起有真实的高度过渡，下方分组标题平滑移动。
- **整体收起为图标栏时的兼容**：Element 的折叠样式用 `.el-menu--collapse > .el-menu-item` 直接子选择器，多了一层容器后匹配不到。没有为此在模板里复制一份菜单项，而是在已有的 `:deep(.el-menu--collapse)` 规则里补上同款（图标居中、隐藏文字）。
- 箭头由"换图标"改为"单个图标旋转 90°"，旋转本身可过渡。
- 品牌名与底部联系人文案加 `fade`。

### 脚本面板标签页（`ScriptPanel.vue`）

两个面板用 `v-show` 切换。元素从 `display: none` 变为可见时 CSS 动画会重新播放，因此在 `.script-body` 上声明一个 opacity 动画即可，不需要改模板结构，也不影响 CodeMirror 实例。

### 执行日志（`ExecutionTerminal.vue`）

两种视图高度固定（收起 38px / 展开约 240px），容器用 `max-height` 过渡，下方内容跟着平滑移动；原有的内容淡入改为令牌时长。

### 步骤气泡（`StepBubbles.vue`）

`<TransitionGroup name="list">`，依赖已有的稳定 `step.id`。编辑态（文本 ↔ 输入框）**没有**加 `mode="out-in"` 过渡：输入框延迟出现会影响焦点与失焦判断。

### 登录表单共用样式

`.login-form / .login-field-row / .login-field-label / .login-field-input / .login-new-form / .cache-tag / .account-tag` 从创建页的 scoped 样式提到 `global.scss`。类名沿用创建页原有的，创建页模板只需补 `login-form` 类。

### 详情页「登录方式管理」

- `el-form`（`label-width=92px`，六字标签在 14px 下必然折行）改为与创建页一致的字段行。
- 宽度 680 → 640。
- 下拉项：文字 + 右侧缓存胶囊（复用 `.cache-tag`）；「新建登录方式…」带 `Plus` 图标并用主色。
- 表单卡片用 `el-collapse-transition` 展开。
- 底部按钮顺序调整为"关闭 在前、主操作在后"，与平台其它弹窗一致。

### 插件（`index.html`）

- **令牌层放在定制样式块顶部**，默认值对齐平台 `variables.scss`；深色模式在原有 `@media (prefers-color-scheme: dark)` 开头覆盖令牌。
- **浅色规则全部改引用令牌，深色块保持不动**：深色块里同样的色值（如 `#1f2937`）是当背景用的，语义不同，不能一刀切。改引用令牌后，原先深色块没覆盖到的元素会自动跟随令牌变深，解决了"白块混在深色卡片里"的问题。
- **深色块补两条遗漏**：工具栏标题（原先深底深字）与「连接平台失败」弹窗。
- **统一规格放在浅色规则之后**：用与原规则相同或更高的选择器优先级覆盖，深色块在其后仍然生效。
- **颜色映射用一次性脚本完成**：约 50 个色值、200+ 处出现，手工替换易漏。脚本先干跑输出统计与可疑项（文字色被用作背景的行），确认后再写回。
- **动效**：遮罩淡入、卡片上浮 + 轻缩放（`display` 切换时重新播放）、步骤项插入淡入。
- 遮罩 `rgba(255,255,255,0.97)` 是"未登录时盖住主界面"的语义，保留为 `--stp-mask` 而不是改成普通弹窗遮罩。

### 插件确认弹窗与弹窗骨架（补充轮）

- **原生弹窗的两个问题**：`confirm()` / `alert()` 阻塞整个面板，且样式与平台无关。3 处原生调用改为 `stpConfirm(options)`：返回 `Promise<boolean>` 的确认弹窗（标题 / 文案 / 按钮文案 / 危险色），以及创建项目失败时的弹窗内就地报错（`#midscene-proj-dialog-error`）。
- **危险操作默认聚焦「取消」**：清空、登出这类操作的确认框，焦点落在「取消」上，回车不会误触；非危险操作聚焦「确定」。关闭按钮 / 点遮罩 / `Esc` 一律按取消处理。`Esc` 的处理放在最前面：确认框开着时只关确认框，不连带关掉下面的弹窗。
- **MV3 禁止内联事件**：所有按钮在 `waitForElements` 里用既有的 `bindOnce` 绑定，不在 HTML 里写 `onclick`。
- **5 个弹窗统一骨架**：`.stp-dialog` → `.stp-dialog-header`（标题 + 28px 关闭按钮）/ `.stp-dialog-body` / `.stp-dialog-footer`（按钮右对齐、自适应宽度）。与平台 `el-dialog` 同构。登录遮罩是阻断式的，不给关闭按钮，登录按钮保持通栏。
- **只改结构不改色**：四个弹窗原有的 ID 级颜色规则保留，骨架通过共享类 + 少量同优先级的覆盖实现（底部按钮 `flex: 0 0 auto; min-width: 72px`、`margin-top: 0`），不重写原有样式块。
- **工具栏「随机数 / 清空」底色**：原为写死的白底，深色模式下贴在深色工具栏上、「清空」对比度只有 2.87。改为 `--stp-fill`（深色自动变深）。

### 路由切换过渡（补充轮）

- `<router-view v-slot="{ Component }">` + `<transition name="page" mode="out-in">`，`key` 由 `route.fullPath` 改为 `route.path`。
- **为什么 key 用 path**：`fullPath` 下查询参数一变就整页重挂载，叠加过渡后搜索、切 tab 之类只改 query 的场景会闪。全站没有任何页面读取 `route.query`（只有详情页读 `params.id`），改 `path` 不影响行为，路径变化（含 `/detail/:id` 换用例）仍会重挂载。
- **为什么是 out-in 而不是同时**：两个页面同时存在时旧页要脱离文档流，`main` 的高度会跳。离开只用 `fast`（150ms）、进入 `base`（200ms），总时长与原先一个 `0.3s` 动画相当。
- **删掉 `App.vue` 的旧动画**：原先 `.page-view { animation: pageFadeIn 0.3s ease }` 写死时长、只有进入没有离开，且 CSS 动画的优先级高于过渡，会和新的 `page` 过渡抢同一组属性。
- 过渡期间页面根节点带 `transform`，会成为 `position: fixed` 后代的包含块。弹窗都走 Teleport 挂在 `body` 上，不受影响；过渡结束（约 200ms）后 `transform` 恢复为 `none`。

### 颜色令牌体系（补充轮）

`variables.scss` 新增三组令牌，都用 Sass 从品牌色派生，改品牌色时整组跟随：

| 组 | 令牌 | 用途 |
|---|---|---|
| 状态色 / 分类色四级衍生 | `--color-{primary,success,warning,danger,info,violet,orange,cyan}-{soft,soft-hover,border,text}` | 标签、徽标、提示条：浅底（92% 白）→ 浅底悬停（84% 白）→ 浅底上的边框（70% 白）→ 浅底上的深字（20% 黑） |
| 代码区主题 | `--code-bg / -bg-elev / -bg-hover / -border / -border-strong / -text / -text-secondary / -text-muted / -success / -warning / -danger` | 脚本面板、执行终端、YAML 源码框、缓存查看、AI 推理代码块、报告里的代码块 |
| 语法色 | `--code-syn-{keyword,variable,function,constant,type,operator,comment,string}` | CodeMirror 高亮 |

- **为什么派生而不是手写**：原先页面里混着 Element 默认色、Tailwind 灰阶和成对的浅底 / 深字（`#fffbeb` + `#d97706`），同一语义有七八个近似色。统一成"品牌色 + 四级衍生"后，标签、提示、图表用的是同一组状态色（例如首页图表的成功 / 失败柱子原先用 Element 的 `#67c23a` / `#f56c6c`，和旁边的标签不是一个红绿）。
- **代码区为什么单独一套**：四个组件各用一套深色主题（GitHub Dark / VS Code / Tokyo Night / One Dark）。它们是有意做成深色的"代码画面"，不适合并入浅色语义令牌，但应该只有一套。
- **CodeMirror 换主题**：`components/code/code-theme.ts` 用 `--code-*` / `--code-syn-*` 定义 `EditorView.theme` + `HighlightStyle`，替换 `@codemirror/theme-one-dark`（该依赖暂留在 `package.json`，只是不再引用）。
- **canvas 取色**：ECharts 画在 canvas 上，`var()` 不生效。`utils/designTokens.ts` 的 `cssColor(token, fallback)` 在运行时读 `:root` 上的实际值，`alphaColor(hex, a)` 生成渐变用的 `rgba()`；`chartColors` 提供成功 / 失败 / 警示 / 主色四个语义色。颜色的唯一来源仍是 `variables.scss`。
- **迁移用一次性脚本 + 逐条审核**：约 190 个色值、340 处出现。脚本按"属性角色"（文字 / 背景 / 边框 / 阴影）选令牌，干跑输出全部映射与未映射项，人工审核后才写回。保留的例外：品牌色底上的白字、白色半透明遮罩、数据可视化调色板。

## 4. 风险与取舍

| 风险 | 处理 |
|---|---|
| 颜色迁移脚本误伤 `<script>` 段里的 ECharts 取值（`var()` 在 canvas 里无效） | 审计全部 `<script>` 段的替换；报告页 `colorByType`、SVG 图标与 `types/index.ts` 的状态色还原为字面值（数据可视化色板，属例外） |
| Sass 把 `violet` / `orange` / `cyan` 当成 CSS 颜色值（构建告警，未来可能输出非法 CSS） | `@each` 的 key 全部加引号 |
| 页面在路由过渡期间 `transform` 影响 `fixed` 定位 | 弹窗走 Teleport；过渡结束后恢复 `none`，界面回归有断言 |
| 路由 key 改 `path` 后依赖 query 重挂载的页面失效 | 全站无页面读取 `route.query`；回归脚本断言"查询参数变化不重挂载、路径变化重挂载" |
| 回归脚本在应用首次路由解析完成前就跳转，偶发被初始导航覆盖回首页 | 脚本等 `.page-view` 挂载 + 网络空闲后再跳转（`MainLayout` 在 router-view 之外，菜单出现不代表路由就绪） |
| 侧边栏多一层容器影响 el-menu 折叠样式 | 补了同款规则；界面实测收起后 12 个图标项、文字宽度为 0 |
| `TransitionGroup` 删除时绝对定位导致布局跳动 | 容器加 `position: relative`，离开项宽度 100% |
| 展开 / 收起的元素带外边距 | 改内边距 |
| 插件一次性替换误伤 | 干跑核对；深色块不参与替换；渲染检查覆盖 5 个弹窗 × 2 种主题 |
| `--duration-*` 归零后 `el-collapse-transition` 仍按 Element 自己的时长 | 同时覆盖了 `--el-transition-duration` |
