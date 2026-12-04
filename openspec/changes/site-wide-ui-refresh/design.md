# Design: site-wide-ui-refresh

## D1 Design Tokens：一个来源，同时驱动项目变量与 Element Plus 主题

**现状**：`variables.scss` 定义了 `--color-*` 等变量，但只有 2 个文件在用；页面的 `<style>` 里约 260 处写死 Element 默认色；`--el-*` 主题变量从未被覆盖，所以组件库一直是默认蓝。

**方案**：`variables.scss` 重写为单一来源。顶部一组 SCSS 原始值（`$primary`、`$text-*`、`$border-*`、`$bg-*`、圆角、阴影、字体），在 `:root` 里同时输出：

- 项目变量 `--color-* / --shadow-* / --border-radius-* / --spacing-*`（名字保持不变，页面无感）
- Element Plus 主题变量 `--el-color-primary` 及 light-3/5/7/8/9、dark-2，`--el-text-color-*`、`--el-border-color-*`、`--el-fill-color-*`、`--el-bg-color-*`、`--el-box-shadow-*`、`--el-border-radius-*`、`--el-font-*`，以及 table / card / dialog / menu / tag / empty / popper 的组件级变量

**理由**：Element 组件直接消费 `--el-*`，覆盖后全部组件一次性换肤，不需要逐个组件改样式；状态色的浅色档用 `mix()` 从原始值派生，改主色只需改一行。`mix()` 的结果经过 `solid()` 取整再输出，避免 Sass 输出 `rgb(237.2, …)` 这种小数通道值。

### 色板

| Token | 值 | 用途 |
|---|---|---|
| Primary | `#4d6bfe` | 唯一强调色：主按钮、选中态、链接、焦点 |
| Success / Warning / Danger / Info | `#2e9e6e` / `#d9852b` / `#d64545` / `#646a7b` | 状态色，低饱和 |
| Text Primary / Regular / Secondary | `#252930` / `#4a5060` / `#868d9d` | 标题 / 正文 / 辅助 |
| Border base / light / lighter | `#d8dce5` / `#e3e6ee` / `#ebeef4` | 输入框 / 分隔 / 卡片 |
| Background page / card / hover | `#f5f6f8` / `#ffffff` / `#f2f3f7` | 页面 / 容器 / 悬停 |
| Radius small / base / large | `4px` / `8px` / `12px` | 标签 / 按钮与输入框 / 卡片与弹窗 |
| Shadow light / base / dark | 两层低透明度 | 卡片 / 浮层 / 弹窗 |

字体：`system-ui, -apple-system, 'Segoe UI', 'PingFang SC', 'Microsoft YaHei', …`；字号沿用 Element 的 12 / 13 / 14 / 16 / 18 / 20 体系；标题字重 600，按钮 500。

### 写死主色的迁移

换主色后，页面 `<style>` 里写死的 `#409eff` 会与新主色并存。用一次性脚本把 `<style>` 块内的三组字面量机械替换为变量（模板与 `<script>` 内的出现不动，JS 里的颜色数组无法使用 CSS 变量）：

| 原值 | 替换为 |
|---|---|
| `#409eff` | `var(--el-color-primary)` |
| `#53a8ff` | `var(--el-color-primary-light-3)` |
| `#ecf5ff` | `var(--el-color-primary-light-9)` |

共 15 个文件 38 处（迁移前样式块内 `#409eff` 31 处、`#ecf5ff` 9 处），每个文件增删行数相等（纯行内替换，压缩单行文件未被重排）。事先确认这些字面量没有参与 `darken()/lighten()/mix()` 等需要具体色值的 SCSS 函数。迁移后样式块内这三组字面量为 0。其余写死的中性色（`#909399`、`#606266` 等，当前 228 处）与新色板接近，留到逐页重构时替换。

## D2 布局壳

- **侧栏**：深蓝渐变改为白底 + 右侧 1px 分隔线；菜单项 42px、圆角 8px，选中态为浅强调底 + 强调色文字；填充图标换成线性图标（`HomeFilled → House`、`WarningFilled → Warning`、`UserFilled → Avatar`、设置类用 `Tools` 区分）；按原有顺序加分组小标题（工作台 / 测试资产 / 结果与分析 / 工具 / 设置），不改变菜单项与顺序
- **侧栏可滚动**：旧实现 `overflow: hidden` 且无滚动，13 项 × 56px 在 720 高度下底部菜单会被裁掉。改为 `el-scrollbar`，矮屏下可滚动
- **自动折叠**：窗口宽度 < 1440 自动收起为 64px；用户手动切换后以用户选择为准并记入 `localStorage`。规则抽在 `utils/sidebarCollapse.ts`（见 D4）
- **顶栏**：阴影改为 1px 底边线；折叠按钮改为原生 `<button>`（可键盘聚焦，带 `title` / `aria-label`）；页面标题移到左侧紧跟折叠按钮，右侧只留项目切换与用户菜单；用户菜单加首字母头像
- **主内容**：内边距 `clamp(16px, 1.25vw, 28px)`；窗口 ≥ 2200px 时内容最大宽度 1800px 并居中，避免超宽屏无限拉伸。顶栏高度保持 60px，页面里 `calc(100vh - 60px)` 的既有假设不受影响

## D3 登录页

紫色渐变整屏背景 + 大阴影卡片 → 浅色页面底 + 顶部一点品牌色晕染；卡片 400px、1px 边框、轻阴影；顶部加品牌标识，标题 22px。表单字段、校验规则、回车登录、创建用户弹窗全部不变。

## D4 折叠规则的单测

`resolveSidebarCollapsed(manual, narrow)` 与 `readStoredCollapse(storage)` 是纯函数，Vitest 覆盖四种情形：未手动操作时跟随断点、手动操作后覆盖断点、存储值只有明确的 `true/false` 才生效、读取约定键名。

## D5 基础组件外观（只动外观）

在 `global.scss` 里做少量全局补充，均不改变行为：弹窗 `max-width: calc(100vw - 32px)` 兜底小屏溢出；表头字重 500；分页按钮透明底；下拉项悬停为浅强调底；加载遮罩透明度略降；滚动条 6px；键盘焦点环（仅 `:focus-visible`）；过渡时长统一 0.2s、位移收敛到 8px。

## 约束

- 业务功能零改动：路由、菜单项、事件处理、状态管理、接口调用均未修改
- 仅 PC 桌面端：不做移动端布局，不加移动端专属代码
- 不引入新依赖
