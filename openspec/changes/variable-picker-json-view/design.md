# Design: variable-picker-json-view

## D1 视图切换

- `VariablePickerDialog` 新增 `viewMode: 'list' | 'json'`，默认 `'list'`；弹窗 `open` 时重置为 `'list'` 并清空关键字与折叠状态。
- 头部在列表态显示搜索框，在 JSON 态显示“完整变量树（只读 JSON）”与操作按钮（展开全部 / 折叠全部 / 复制 JSON）；`列表 / JSON` 切换按钮与变量数量始终显示。

## D2 JSON 视图（可折叠、叶子可引用）

- 纯函数 `buildJsonViewLines(nodes, collapsedPaths)` 把 `PickerNode` 树展开为逐行模型 `PickerJsonLine`：
  - 根包裹 `{` `}`；对象键带 JSON 引号，数组元素不显示键；
  - 叶子行带 `leafPath`，值为 JSON 化文本；容器行 `isContainer`，闭合括号独立成行；
  - 展开态容器行 `value` 为 `{` / `[`，闭合行带 `comma`；折叠态隐藏子行与闭合行，容器行显示 `{ … }` / `[ … ]` 并承接该节点的逗号；
  - 折叠状态由组件 `collapsed: Set<path>` 维护，按节点路径切换。
- 点击叶子行 → 复用列表视图的 `pickPath(path)`（emit `pick` 并关闭弹窗），路径带 `case.` / `env.` 前缀（带来源树）。
- 点击对象 / 数组行 → 切换该节点折叠；工具条“折叠全部”使用树内全部非叶子路径，“展开全部”清空集合。
- “复制 JSON”使用 `pickerJsonText` 复制完整 JSON 文本；JSON 视图空树时展示空提示。
- JSON 视图按 `treeData` 渲染（与列表视图一致，带来源时过滤掉空分组）。

## D3 验证

- 纯函数单测：JSON 文本（普通树 / 带来源树 / 空值）、JSON 行结构、折叠行为、空节点（`variablePicker.test.ts`）。
- `vue-tsc --noEmit` 与前端全量 Vitest 通过。
