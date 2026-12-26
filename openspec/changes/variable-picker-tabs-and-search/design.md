# Design: variable-picker-tabs-and-search

## D1 首弹联想顶部搜索框（CodeMirror）

- `placeholderCompletion()` 为每个编辑器创建共享 `PlaceholderSearchState`（`keyword / active / first`），同时传给补全源与新增的 `placeholderSearchBox(search)` 扩展；仅在宿主提供 `onShowAll`（可编辑场景）时挂载搜索框。
- `placeholderCompletionSource` 读取 `search.keyword`：
  - 为空：保持原有 `suggestPaths` 逐级补全；
  - 非空：调用 `searchVariableCandidates(root, keyword)` 在全部叶子（`flattenLeaves`）中按路径 / 值包含关键字过滤，路径命中排在值命中之前，最多 50 条；带来源树路径保留 `case.` / `env.` 前缀并带 `source`。
- 搜索态候选项 `apply` 以 `placeholderContentStart(view, from)` 为起点整段替换 `${` 之后到光标的内容并补 `}`；无匹配时追加不可插入的“没有匹配的变量”提示项，保证弹窗不因空列表关闭。
- `placeholderSearchBox` 使用 `ViewPlugin` 在 `.cm-tooltip-autocomplete` 顶部注入 `.cm-placeholder-search` 输入框：
  - `input` 事件更新 `search.keyword` 并调用 `startCompletion(view)` 就地刷新选项（CodeMirror 复用同一弹窗 DOM，仅替换列表，搜索框与焦点保留）；
  - `Enter` 调用 `search.first` 的 `apply` 后关闭补全并聚焦编辑器；`Esc` 关闭补全并聚焦编辑器；
  - 阻止输入框 `mousedown` / `keydown` 冒泡，避免触发 CodeMirror 选择候选或编辑器快捷键；
  - 通过微任务同步处理弹窗延迟挂载 / 移除；弹窗关闭或焦点回到编辑器时清空搜索词（重新触发一次补全）。
- 样式通过 `EditorView.baseTheme` 注入，沿用项目 CSS 变量。

## D2 全景弹窗按来源分页签

- `splitPickerSources(root)` 纯函数：
  - 带来源虚拟树：取顶层 `case` / `env` 分组的子节点作为各自页签的树（节点路径保留前缀，插入引用仍为 `case.…` / `env.…`），并取各自原始子树用于 JSON；
  - 普通变量树：全部归入 `env`，路径不带前缀。
- `VariablePickerDialog`：
  - 带来源时渲染 `el-tabs`，页签为「用例变量」「环境变量」并显示叶子数量；非命名空间树不显示页签；
  - 列表视图的 `el-tree`、搜索结果与 JSON 行均基于当前页签节点；切换页签清空搜索词与折叠集合；
  - 打开时默认选中用例变量（用例变量为空且有环境变量时选环境变量）；
  - JSON 视图与“复制 JSON”使用当前页签的原始子树，根对象直接展示该来源的键，不再包 `case` / `env`；列表与 JSON 的叶子引用路径仍带来源前缀。

## D3 验证

- 纯函数单测：`searchVariableCandidates`（路径 / 值匹配、排序、命名空间来源前缀、上限）、`splitPickerSources`（命名空间拆分、路径前缀、子树 JSON 无外壳、普通树归 env）、补全源搜索态与无匹配提示（`placeholder-extension.test.ts`）。
- 前端 `npm test` 全量通过、`npm run type-check`（`vue-tsc --noEmit`）通过。
- 端到端页面验证由用户自行执行（本次不代跑）。
