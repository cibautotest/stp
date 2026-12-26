# Design: case-detail-focus-layout

## 顶部操作区

- `CaseMetaBar` 新增 props：`environmentId`、`caseVarCount`、`caseVarsDirty`；新增事件：`update:environmentId`、`open-vars`。
- 操作区 DOM 顺序固定为：`EnvironmentSelect`（紧凑 140px 宽，标签「环境」）→ 执行配置 → 用例变量（数量徽标 + 未保存圆点）→ 执行 / 停止 → 保存 → 更多下拉。
- 「更多」使用 `el-dropdown`，包含查看测试记录（仅有最近报告时展示）、替换预览、查看缓存；通过 `command` 分发原有事件。
- 操作区按钮使用紧凑水平内边距（11px）并将相邻按钮默认 `margin-left` 归零，改为 6px gap，1366/1280 宽度下不挤压左侧标题与元信息。
- 保存按钮在 `dirty` 为真时右上角显示 6px 红色圆点（`--color-danger`，带卡片底色描边形成角标），按钮本身保持默认文案与样式，不显示「未保存」文字。
- `EnvironmentSelect` 新增可选 `width` prop（默认 `220px`），顶部传入 `140px`；选择/清空只更新 `caseEnvId` 草稿，随用例「保存」提交。

## 用例变量抽屉

- 移除描述区「测试描述 / 用例变量」页签与内嵌变量编辑器；空出的区域由描述气泡/文本编辑器占满。
- 新增 `el-drawer`（`size="min(840px, 94vw)"`，`append-to-body`）：
  - 头部：标题「用例变量」+ 数量 + 未保存标记。
  - 内容：`CaseVariablesEditor` 绑定 `caseVariablesDraft` / `caseVariableSourcesDraft`。
  - 底部：状态提示（已保存 / 有未保存的修改）、关闭、保存（`caseVarsDirty` 为假时禁用）。
- 独立保存 `saveCaseVariables()`：只向 `PUT /api/platform/cases/{id}` 提交 `caseVariables`（空草稿提交 `{}`）与 `caseVariableSources`，成功后用响应值回写 `detail` 与草稿。
- 关闭守卫：
  - `el-drawer` 的 `:before-close` 在草稿脏时拦截并打开确认弹窗，干净时直接 `done()`。
  - 底部「关闭」按钮复用同一判断：脏 → 确认弹窗；干净 → 直接关闭。
  - 三选弹窗：`保存并关闭`（调用 `saveCaseVariables`，成功才关闭）/ `不保存`（把草稿恢复为 `detail` 中已保存值后关闭）/ `取消`（关闭确认框，抽屉保持打开）。
  - 确认框自身的 X / ESC 关闭等同取消。
- 修复 `CaseVariablesEditor`：`onJsonParsed` / `onJsonError` 仅在 `viewMode === 'json'` 时生效，忽略隐藏挂载的 JSON 编辑器首次解析回调，避免打开用例即误判 dirty。提示文案改为中性「保存后生效」。

## 描述 / 脚本双栏

- `workspace` 从 CSS Grid 改为 flex：描述面板 `flex: 1 1 auto; min-width: 0`；脚本面板为不收缩的右侧项，收起时 `width: 0; opacity: 0; visibility: hidden`，展开时宽度由 CSS 变量 `--split-width` 控制并带 200ms 宽度过渡。
- 纯函数 `utils/detailLayout.ts`：
  - 常量：`SPLIT_HANDLE_WIDTH=10`、`SPLIT_DEFAULT_RATIO=0.5`、`SPLIT_MIN/MAX_RATIO=0.3/0.7`、左右最小宽度 `320/360px`。
  - `clampSplitRatio(ratio, usableWidth)`：同时满足百分比与像素下限；约束冲突或输入非法时回退 50/50。
  - `nextSplitRatio(startRatio, deltaX, usableWidth)`：拖拽位移换算比例后复用 clamp。
- 展开宽度公式：`右栏宽 = calc((1 - ratio) * 100% - (1 - ratio) * 10px)`，保证比例基于扣除分隔线后的可用宽度。
- 交互：
  - 收起态右侧边缘中部 absolute 竖排标签 `.script-handle`：箭头 + 竖排「脚本」，带脚本未保存圆点与 Playwright 错误数角标（角标使用与面板相同的 `analyzeScript`）。
  - 展开态渲染 `.split-divider`（10px 拖拽热区 + 居中握把），`pointerdown` 记录起始位置/可用宽度并监听 window `pointermove/up/cancel`，拖拽期间禁用过渡；双击复位 50/50。
  - `ScriptPanel` 增加 `collapsible` prop、`collapse` 事件及顶部「收起」按钮（实心品牌蓝底 + 白色箭头，不随头部空间挤压）；`defineExpose({ setActiveTab })` 支持外部切回 YAML。
  - 窗口 resize 时按当前可用宽度重新 clamp 比例，避免拖宽后缩窗口挤穿最小宽度。
  - `@media (max-width: 1023px)`：隐藏分隔线，展开态脚本面板改为绝对定位覆盖层（`width: min(720px, calc(100% - 40px))`），收起按钮仍在面板头部。
  - 脚本面板始终挂载（不销毁），收起后保留编辑草稿、光标与页签状态。
  - 不读写 localStorage，无状态记忆：每次进入页面 `scriptPanelOpen=false`、`splitRatio=0.5`。

## 阅读宽度与地址

- `.desc-inner` 包裹测试地址、步骤/文本编辑器与底部操作区，`max-width: 960px; margin: 0 auto`，描述区撑满时避免超长行。
- 测试地址仍位于描述面板顶部，输入改为 `size="small"`，行内底部间距由 10px 压缩到 8px。

## 未保存提醒与生成脚本

- `hasUnsavedChanges = dirty || scriptDirty`。
- `onBeforeRouteLeave`：有未保存改动时 `ElMessageBox.confirm`（离开 / 留在此页），取消则阻止导航。
- `window.beforeunload` 事件按同一条件 `preventDefault` + 设置 `returnValue`，卸载时移除监听。
- `confirmGeneratedScript` 回写成功后调用 `scriptPanelRef.value?.setActiveTab('yaml')` 并设置 `scriptPanelOpen = true`。

## 关键决策

- **仅前端改动**：无需后端、执行引擎或镜像变更。
- **抽屉独立保存**：按用户确认，抽屉底部提供保存按钮且只提交用例变量，不影响页面其他未保存草稿；关闭未保存时三选确认。
- **不记忆展开状态**：按用户确认，每次进入默认收起、展开恒 50/50；拖拽比例仅在当前页面生命周期内生效。
- **像素下限用纯函数约束**：拖拽与 resize 共用 `clampSplitRatio`，以 Vitest 覆盖边界，避免只在 CSS 层面无法表达像素 min 约束。
