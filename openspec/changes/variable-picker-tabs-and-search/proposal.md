# Proposal: variable-picker-tabs-and-search

## 背景 (Why)

测试用例详情页编辑步骤时，通过 `${` 引用变量存在两处不便：

1. 第一个联想弹窗只能按光标处已输入的路径片段逐级筛选，变量多时无法直接按变量名模糊查找；
2. “展示全部变量…”弹窗把用例变量与环境变量混在一棵 `case` / `env` 虚拟根下，JSON 视图根节点也包着 `case` / `env`，查看与复制单个来源的变量不够直观。

## 目标 (What)

- **首弹联想弹窗顶部增加变量名模糊搜索框**：
  - 输入关键字时在当前全部变量叶子（用例变量 + 环境变量）中按路径 / 值模糊匹配，结果保留 `case.` / `env.` 来源前缀与来源标签；
  - 点击候选项或回车插入第一项匹配候选（搜索态整段替换 `${` 之后内容），`Esc` 关闭弹窗并回到编辑器；
  - 无匹配时保留弹窗并提示“没有匹配的变量”；弹窗关闭或焦点回到编辑器时清空搜索词。
- **“展示全部变量…”弹窗按来源分页签**：
  - 带来源的虚拟变量树拆成「用例变量」「环境变量」两个页签，列表视图与 JSON 视图都只展示当前页签；
  - 页签标签显示叶子数量，切换页签清空搜索与折叠状态，打开时默认停在有内容的页签；
  - JSON 视图根节点直接是该来源的变量树，不再出现 `case` / `env` 外层（叶子引用路径仍保留前缀）。

## 范围 (Scope)

- In：`frontend/src/utils/placeholder.ts`（`searchVariableCandidates` 纯函数）、`frontend/src/components/code/placeholder-extension.ts`（顶部搜索框注入与搜索态补全）、`frontend/src/utils/variablePicker.ts`（`splitPickerSources` 纯函数）、`frontend/src/utils/variablePicker.test.ts`；`frontend/src/components/common/VariablePickerDialog.vue`；对应单测与 openspec 验证资产。
- Out：后端、执行引擎、插件、`PlaceholderInput` 的 `el-autocomplete` 弹窗未改动。

## 影响

- 仅前端详情页步骤编辑与共享变量弹窗，无接口、SQL、执行语义变更。
- 部署需重新构建前端 dist（`cd frontend && npm run build`）。
