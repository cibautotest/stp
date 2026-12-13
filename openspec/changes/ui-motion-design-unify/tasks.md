# Tasks: `ui-motion-design-unify`

## 1. 动效基线

- [x] 1. `variables.scss` 新增时长 / 缓动令牌，Element 过渡时长跟随，`prefers-reduced-motion` 归零
- [x] 2. `global.scss` 重写过渡类（`fade` / `slide` / `slide-left` / `slide-right` / `zoom` / `list`），删除零引用的 `slide-up / slide-down / slide-fade`

## 2. 前端：补齐过渡

- [x] 3. 侧边栏分组展开 / 收起高度过渡；箭头旋转；品牌名与底部文案淡入；收起为图标栏的样式兼容
- [x] 4. 执行日志展开 / 收起（容器 `max-height` 过渡）
- [x] 5. 详情页描述区：气泡 ↔ 文本编辑淡入淡出
- [x] 6. 步骤气泡列表：新增 / 删除 / 上下移动补位过渡；状态色变化过渡
- [x] 7. 脚本面板标签页切换淡入
- [x] 8. YAML 编辑器任务卡片展开 / 收起
- [x] 9. 创建页：新建登录账号表单、目标网址、优化结果展开；"AI 优化进行中"淡入
- [x] 10. 执行确认弹窗"后续都用这个账户"、未解析占位符提示
- [x] 11. 定时任务表单：执行顺序面板、下次执行时间展开
- [x] 12. 环境编辑器"新建账号"展开；环境列表、变量列表悬停过渡

## 3. 前端：版式修正与统一

- [x] 13. 详情页字数统计横排；操作按钮整组靠右、窄时整组换行；按钮图标由 emoji 改为 `el-icon`
- [x] 14. 详情页「登录方式管理」重排版，与创建页共用登录表单样式（`global.scss`）
- [x] 15. 详情页执行环境提示另起一行
- [x] 16. 已触碰文件里写死的过渡时长（`0.15s / 0.16s / 0.2s / 0.25s / 0.3s`）统一为令牌：`ScriptPanel`、`CaseMetaBar`、`YamlEditor`、`PlaceholderEditor`、`plans`、`config`、`VariableUsageDialog`

## 4. 插件

- [x] 17. 引入 `--stp-*` 令牌层并对齐平台色板；浅色规则硬编码颜色清零
- [x] 18. 圆角统一（6 / 8 / 12px）；按钮 / 输入框 / 弹窗标题统一规格；字体栈对齐平台；去掉 11 / 11.5px 字号
- [x] 19. 弹层出现动画、步骤项插入淡入；6px 细滚动条
- [x] 20. 深色模式：令牌切换，补齐工具栏标题与「连接平台失败」弹窗
- [x] 21. 必填星号、工具栏图标、提示文字的行内样式改为类 / 令牌；「新增补充步骤」去掉 emoji

## 5. 验证

- [x] 22. 前端 `vue-tsc --noEmit` 通过、`vitest` 212 / 212（首轮 207，补充轮新增 `designTokens` 5 条）、`read_lints` 零错误
- [x] 23. 平台界面回归 20 / 20（`verification/ui-check.cjs`，首轮 17 + 路由过渡 3）
- [x] 24. 插件渲染回归 44 / 44（`verification/plugin-check.cjs`，浅色 + 深色；首轮 24 + 弹窗骨架 / 对比度 20）

## 6. 补充轮：剩余项（原「未做」25–28）

- [x] 25. 页面间路由切换动画：`<transition name="page" mode="out-in">`，key 改 `route.path`（查询参数变化不重挂载）；删除 `App.vue` 硬编码 0.3s 的旧页面动画
- [x] 26. 全站硬编码颜色清理：约 340 处 → 令牌；新增状态色 / 分类色四级衍生、代码区主题 `--code-*`、语法色 `--code-syn-*`；CodeMirror 换成令牌主题；图表经 `utils/designTokens.ts` 运行时取色
- [x] 27. 插件原生 `confirm()` / `alert()` 替换（3 处）；5 个弹窗骨架统一；下拉选项与缓存提示去 emoji；工具栏「随机数 / 清空」底色改令牌（深色下对比度不足）
- [x] 28. 插件在真实 Chrome 扩展环境验收（`verification/plugin-live.cjs` 21 / 21）
- [x] 29. 颜色令牌界面回归（`verification/ui-color-check.cjs` 9 / 9）与 `designTokens` 单测（red → green）

## 7. 未做

- [ ] 30. 服务器部署：前端 dist + 插件目录重新打包（需用户明确要求）
