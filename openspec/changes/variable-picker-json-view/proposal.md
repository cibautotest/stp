# Proposal: variable-picker-json-view

## 背景 (Why)

测试步骤编辑时输入 `${` 的联想列表与“展示全部变量…”全景选择器（`VariablePickerDialog`）目前只有树形列表视图；用户想确认变量的整体 JSON 结构（尤其是用例变量 / 环境变量的嵌套 JSON）时不直观。变量编辑器（`EnvironmentEditor` / `CaseVariablesEditor`）已有列表 / JSON 双视图。

## 目标 (What)

“展示全部变量…”弹窗新增 **列表 / JSON** 视图切换：

- 默认仍为**列表**视图（搜索 + 树形浏览，点击叶子插入），现有行为不变；
- **JSON** 视图展示当前变量树（2 空格缩进，带来源时输出 `case` / `env` 分组）：
  - **点击叶子节点直接引用**（插入完整路径并关闭弹窗，与列表视图一致）；
  - 对象 / 数组节点可点击**折叠 / 展开**，工具条提供“展开全部 / 折叠全部 / 复制 JSON”；
  - 折叠节点显示 `{ … }` / `[ … ]` 并保留 JSON 逗号语法；
- 视图切换、折叠状态在弹窗每次打开时重置。

## 范围 (Scope)

- In：`frontend/src/utils/variablePicker.ts`（`pickerJsonText`、`buildJsonViewLines` 纯函数）、`frontend/src/components/common/VariablePickerDialog.vue`（视图切换、JSON 行渲染与折叠 / 引用交互）、对应单测。
- Out：JSON 编辑、在 JSON 视图内搜索；后端、执行引擎无改动。

## 影响

- 仅前端共享弹窗，所有入口（`PlaceholderEditor` / `CodeViewer` / `PlaceholderInput` 的“展示全部变量…”）同步生效；无 SQL、无接口变更。
