# Evidence: `ui-motion-design-unify`

日期：2026-12-05。首轮约 19:20–20:40；补充轮约 21:00–23:30。本机环境（前端 dev :3000、platform :8081）。

## 0. 补充轮最终结果（最新）

| 项 | 结果 |
|---|---|
| 前端 `npm run type-check`（`vue-tsc --noEmit`） | 退出码 0 |
| 前端 `npm test`（`vitest run`） | 17 个文件 **212 / 212 通过**（首轮 207 + `designTokens` 5） |
| 前端生产构建 `vite build`（输出到临时目录后已删除） | `✓ built in 17.29s`，无 error |
| `read_lints`（补充轮改动的 30+ 个文件，分批） | 0 条 |
| 平台界面回归 `ui-check.cjs` | **20 / 20**（连跑 3 次一致），页面错误 0 |
| 颜色令牌界面回归 `ui-color-check.cjs` | **10 / 10**（连跑 3 次一致；加图表断言前 9 / 9 连跑 8 次一致） |
| 插件渲染回归 `plugin-check.cjs` | **44 / 44**（浅色 22 + 深色 22） |
| 插件真实扩展回归 `plugin-live.cjs` | **21 / 21**，页面脚本异常 0 |
| 后端 / 执行引擎 | 本轮未改动，无需编译 |

### 0.1 颜色令牌界面回归输出（`ui-color-check.cjs`）

```
PASS login :: 200
PASS 源码引用的自定义令牌全部有定义 :: 引用 76 个，缺失：无
PASS 状态色四级衍生由品牌色派生（以 warning 为例） :: #fcf5ee,#f9ebdd,#f4dabf,#ae6a22
PASS 代码区主题令牌已生成
PASS 代码编辑器底色 / 文字 / 行号取自 --code-* 令牌 :: {"bg":"rgb(13, 17, 23)","color":"rgb(201, 214, 228)","gutterBg":"rgb(13, 17, 23)","gutterColor":"rgb(93, 107, 125)"}
PASS 语法高亮生效（关键字 / 字符串 / 注释等多种语法色） :: rgb(198, 120, 221) rgb(201, 214, 228) rgb(152, 195, 121) rgb(125, 135, 153) rgb(97, 175, 239) rgb(229, 192, 123) rgb(86, 182, 194) rgb(224, 108, 117)
PASS 脚本面板 IDE 底色与编辑器同源（--code-bg） :: rgb(13, 17, 23)
PASS 替换预览卡片底色 / 边框取自令牌 :: {"bg":"rgb(255, 255, 255)","border":"rgb(216, 220, 229)"}
PASS 图表取品牌状态色：画布含成功色与危险色像素，且无 Element 旧红绿 :: {"success":685,"danger":39842,"legacy":0}
PASS 全程无页面错误

10/10 PASS
```

### 0.2 路由过渡输出（`ui-check.cjs` 新增 3 项）

```
PASS 查询参数变化不重挂载页面（无闪烁）
PASS 路由切换有过渡（过程中出现淡出 / 淡入）并收敛到不透明、无位移 :: 0.973591,0.648148,0.11178,0,0,0,0.499015,0.807689 → {"opacity":"1","transform":"none","probe":false}
PASS 路径变化后页面重挂载
```

采样间隔 45ms：前 3 个值是旧页淡出，中间的 0 是 out-in 的空档，后 2 个值是新页淡入。

### 0.3 插件真实扩展回归输出（`plugin-live.cjs`）

```
PASS MV3 service worker 启动 :: eejkakofchpbjejhjkkfnbbjcmhiganp
PASS 登录遮罩初始显示、无关闭按钮
PASS 登录成功进入项目选择
PASS 选择项目后进入就绪态（显示用户与登出按钮） :: project=2128679162344361986
PASS 步骤列表按状态渲染：失败不勾选、成功与进行中默认勾选 :: [true,false,true]
PASS 项目目录来自平台接口 :: options=3
PASS 登录角色来自平台接口、新建项无 emoji :: — 请选择登录角色 — | 新建登录账号…
PASS 新增补充步骤动态行可创建 :: rows=2
PASS 导出弹窗右上角关闭生效
PASS 随机数弹窗打开即生成预览
PASS 随机数弹窗右上角关闭生效
PASS 清空弹出确认框（标题 + 危险色）
PASS 危险操作默认聚焦「取消」
PASS 取消后关闭且步骤日志保留
PASS 确定后步骤日志清空
PASS Esc 关闭确认框且仍为登录态
PASS 确认框右上角关闭 = 取消
PASS 确定后回到登录页、token 清除
PASS 项目弹窗右上角关闭回到登录页
PASS 创建项目失败改为弹窗内就地报错（无原生 alert） :: 网络错误，请检查平台是否已启动
PASS 全程无页面脚本异常

21/21 PASS
```

全程只读：不创建用例；「创建项目」的 POST 请求被脚本拦截为失败，不会真正建项目。清空 / 登出操作作用于临时浏览器 profile，不影响开发者的真实插件数据。

### 0.4 插件渲染回归新增断言（`plugin-check.cjs`，44 项）

首轮 24 项的基础上新增 20 项：

```
PASS [light] #midscene-random-btn 文字对比度 ≥ 3 :: rgb(77, 107, 254) on rgb(242, 243, 247) ratio=3.91
PASS [light] #midscene-clear-btn 文字对比度 ≥ 3 :: rgb(214, 69, 69) on rgb(242, 243, 247) ratio=3.95
PASS [light] #midscene-export-btn 文字对比度 ≥ 3 :: rgb(255, 255, 255) on rgb(77, 107, 254) ratio=4.33
PASS [light] urlconfig 弹窗骨架：标题栏 / 内容 / 底部按钮，左对齐，28px 关闭按钮 :: {"r":"12px","pad":"0px","align":"left","header":true,"body":true,"footerAlign":"flex-end","closeSize":[28,28] …}
…（random / project / confirm 同款；auth 为「登录遮罩无关闭按钮」）
PASS [light] 确认弹窗危险操作按钮 = 危险色令牌 :: rgb(214, 69, 69)
PASS [dark] …（同上 10 项，深色取值）
```

### 0.5 单元测试（red → green）

```
FAIL src/utils/designTokens.test.ts … Failed to load url ./designTokens   ← 先写测试，模块不存在
✓ src/utils/designTokens.test.ts (5 tests) 4ms                             ← 实现后
Test Files  1 passed (1)   Tests  5 passed (5)
```

### 0.6 颜色迁移统计（一次性脚本干跑输出）

范围：`frontend/src` 下 `.vue / .scss / .ts`（排除 `variables.scss`、`*.test.ts`、`components/charts/*`），按属性的语义角色（文字 / 背景 / 边框 / 阴影）选令牌。

```
    59  components/yaml/YamlEditor.vue            22  views/reports/index.vue（干跑数；脚本段的 ECharts / SVG 取值随后还原，最终只改样式段 3 行）
    49  components/detail/ScriptPanel.vue         18  components/common/ResolvedPreview.vue
    28  components/detail/CaseMetaBar.vue         17  views/detail/index.vue
    25  components/common/ExecutionTerminal.vue   …（其余 15 个文件 1–24 处）
    24  components/env/ImportVariablesDialog.vue
```

- 干跑：**396 处可替换 / 23 个文件**；首轮未映射 24 处逐条核对——补进映射表 10 个色值（VS Code 终端灰阶的滚动条 / 角标底色、深色代码块底 / 字、报告 markdown 里的代码块），其余为品牌色底上的白字与 ECharts / SVG 取值。
- 应用后从 `git diff` 实测：被替换掉的含硬编码颜色的旧行 **326 行**；新增行内令牌出现 408 次（含首轮动效改动已引入的令牌引用，是上界）。
- 应用后审计 `<script>` 段里的替换：`code-theme.ts`、`placeholder-extension.ts`（CodeMirror 样式模块，最终进 CSS）与 `home/index.vue` 的告警 HTML 字符串可保留；`reports/index.vue` 的 `colorByType`、节点色、标签色与 `types/index.ts` 的 `STATUS_CONFIG.color` 属于数据取值，从 HEAD 字节级还原，只重新应用样式段 3 行。
- 最终非例外文件里剩余的硬编码颜色（实测扫描）：**6 处** —— 白色半透明遮罩 3 处（`rgba(255,255,255,0.72 / 0.8 / 0.88)`）、品牌色底上的白字 3 处（`color: #fff`），均为有意保留；另有 `designTokens.ts` 的回退值。
- 顺带修掉一处既有的悬空引用：`views/config/index.vue` 的 `var(--color-border)`（该令牌从未定义）→ `var(--color-border-base)`。C1 断言保证以后不再出现同类问题。
- Sass 告警 "You probably don't mean to use the color value violet / orange / aqua in interpolation"：`@each` 的 key 未加引号被当成 CSS 颜色名，已加引号；产物核对 `--color-violet-soft: #f5effe` 等值正确。

### 0.7 真实扩展环境的加载方式

- 官方 Chrome（本机 155）已不支持 `--load-extension`；Playwright 默认的 headless shell 不支持扩展。最终用本机已有的完整版 Chromium（`ms-playwright/chromium-1243`）+ `ignoreDefaultArgs: ['--disable-extensions']`，MV3 service worker 正常启动。
- 排查过程中试过的无效组合：`channel: 'chrome'` 无头 / 有头（均 `ERR_BLOCKED_BY_CLIENT`）。

### 0.8 回归脚本自身的时序问题（已修，与产品改动无关）

`ui-color-check.cjs` 一度约 1/3 概率在进入详情页时超时。给 `history` API 打桩后拿到调用栈：失败时应用的**首次路由解析在 559ms 才完成**（`finalizeNavigation → #/home`），而脚本在 498ms 就改了 hash，导航被初始导航覆盖。原因是 `MainLayout` 在 `App.vue` 里直接渲染、不在 router-view 之内，「菜单出现」不代表路由就绪。脚本改为等 `.page-view` 挂载 + 网络空闲后再跳转，之后连跑 8 次 + 3 次全部通过。`ui-check.cjs` 有同样的隐患，一并加固。真实用户无法在页面加载 0.5 秒内点击，产品侧不需要改。

## 1. 首轮自动化检查（历史）

| 项 | 结果 |
|---|---|
| 前端 `vue-tsc --noEmit` | 退出码 0（改动全部完成后跑了两轮，均为 0） |
| 前端 `vitest run` | 16 个文件 **207 / 207 通过** |
| `read_lints`（18 个改动文件，分三批） | 0 条 |
| 平台界面回归 `ui-check.cjs` | **17 / 17**，页面错误 0 |
| 插件渲染回归 `plugin-check.cjs` | **24 / 24**（浅色 12 + 深色 12） |

两个回归脚本在归档到 `verification/` 并改为相对路径后都复跑过一次，结果相同。

## 2. 平台界面回归输出

```
PASS login :: 200
PASS 分组展开有高度过渡（收起 0 → 中间态 → 展开） :: before=0 mid=35.859375 after=136 midMaxHeight=130px
PASS 展开后箭头旋转 90° :: matrix(0, 1, -1, 0, 0, 0)
PASS 分组收起时下方内容平滑上移 :: midTop=334 finalTop=242
PASS 收起为图标栏：无分组标题、12 个图标项、无文字 :: items=12 textWidth=0
PASS 再次展开：分组标题恢复
PASS 字数统计横排（宽度 > 高度，单行） :: {"w":88.78125,"h":18,"text":"2 行 · 34 字符"}
PASS 描述区操作按钮 3 个且都可见 :: 3
PASS 切换为文本编辑
PASS 切回步骤气泡
PASS 「绑定登录方式」标签单行不折行 :: {"h":19.5,"lines":1,"text":"绑定登录方式"}
PASS 下拉里有带图标的「新建登录方式…」
PASS 选新建后表单卡片带高度过渡展开 :: mid=119.3125 full=305.5
PASS 表单字段：类型 / 登录网址 / 账号 / 密码 / 统一登录 :: 类型|登录网址|账号|密码|统一登录
PASS 底部按钮顺序：关闭 在前、主操作在后 :: 关闭|保存并绑定
PASS 创建页新建登录表单与详情弹窗同一套样式 :: {"h":274,"bg":"rgb(245, 246, 248)","r":"8px","labels":["登录类型","登录网址","账号","密码"]}
PASS 全程无页面错误
```

- `mid` 是点击后 100ms 采到的高度，`after` 是 600ms 时的高度，说明展开是渐变的而不是瞬间出现。
- 第一轮跑出 17 / 17 之后，从截图里发现执行环境旁的提示文字被挤成三行窄条，补改后复跑仍为 17 / 17（该项没有单独的断言，以截图 `ui-detail-desc.png` 为证）。

## 3. 插件渲染回归输出

```
PASS [light] 主按钮底色 = 主色令牌（深色下取提亮值） :: rgb(77, 107, 254)
PASS [light] 主按钮圆角 6px、字号 12px
PASS [light] 字体栈与平台一致 :: system-ui, -apple-system, "Segoe UI", "PingFang SC", …
PASS [light] 工具栏标题与底色对比充足 :: rgb(74, 80, 96) on rgb(255, 255, 255)
PASS [light] 输入框圆角 8px :: 8px
PASS [light] 弹窗圆角 12px + 出现动画 :: 12px stp-pop
PASS [light] 步骤项插入动画 :: stp-fade
PASS [light] 必填星号用危险色令牌 :: rgb(214, 69, 69)
PASS [light] urlconfig 弹窗：圆角 12px、底色随主题、出现动画 :: 12px rgb(255, 255, 255) stp-pop
PASS [light] random   弹窗：… :: 12px rgb(255, 255, 255) stp-pop
PASS [light] auth     弹窗：… :: 12px rgb(255, 255, 255) stp-pop
PASS [light] project  弹窗：… :: 12px rgb(255, 255, 255) stp-pop
PASS [dark]  主按钮底色 = 主色令牌（深色下取提亮值） :: rgb(110, 134, 255)
…（P2–P8 同浅色）
PASS [dark] 工具栏标题与底色对比充足 :: rgb(229, 231, 235) on rgb(31, 41, 55)
PASS [dark] urlconfig 弹窗：… :: 12px rgb(31, 41, 55) stp-pop
PASS [dark] random / auth / project 弹窗：… :: 12px rgb(31, 41, 55) stp-pop
```

第一轮是 18 / 22，四项未通过的原因与处理：

| 未通过项 | 原因 | 处理 |
|---|---|---|
| `[light/dark] 主按钮字号 13px` | 检查脚本的预期写错了（工具栏按钮保持 12px） | 改检查预期为 12px |
| `[dark] 主按钮底色` | 深色下主色令牌本来就应该提亮 | 改检查预期为深色取值 |
| `[dark] urlconfig 弹窗底色是白色` | 真问题：原有深色块没覆盖这个弹窗 | 在深色块里补了卡片、输入框、按钮 |
| （截图发现）深色下工具栏标题深底深字 | 原有深色块没覆盖标题 | 在深色块里补了标题颜色，并加了一条对比度断言 |

### 3.1 颜色替换统计（一次性补丁脚本干跑输出）

替换范围：`index.html` 定制样式块里 `/* Export toolbar */` 到 `/* Dark mode support */` 之间的浅色规则。深色块不参与替换。

```
   23  #3388FF → var(--stp-primary)        13  border-radius: 4px → var(--stp-radius-sm)
   13  #D1D5DB → var(--stp-border-strong)  13  border-radius: 6px → var(--stp-radius)
   13  #9CA3AF → var(--stp-text-4)         11  #374151 → var(--stp-text-2)
    9  #111827 → var(--stp-text-1)          7  rgba(51,136,255,0.15) → color-mix(… var(--stp-primary) 15% …)
    6  #1A75FF → var(--stp-primary-hover)   6  #DC2626 → var(--stp-danger)
    …（其余色值 1–5 处，合计约 50 个色值）
```

- 替换后浅色区剩余硬编码颜色：**无**（`#fff` 除外）
- 干跑标出的 3 条"可疑项"都是禁用态按钮的灰底（`background: #9ca3af`），映射到占位灰是合理的
- 行内样式：6 处必填星号、1 处工具栏问号图标、2 处提示文字改为类 / 令牌，数量与预期逐项核对后才写回
- 写回后总行数 1241 → 1410（新增令牌块、统一规格块、动效块、滚动条块与深色补丁）

## 4. 其它说明

- 本轮同时按用户要求重启了 3001 执行引擎（`PORT=3001` + `node dist/index.js`，`/health` 就绪），加载上一轮修复后的 `dist`。
- `openspec.yaml`、`package-lock.json`、`pnpm-lock.yaml` 三个文件 `git diff` 为空，只是换行符（autocrlf）造成的"假修改"；`git add` 后暂存区为空，没有可提交的内容。
