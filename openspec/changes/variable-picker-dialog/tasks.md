# 任务：变量全景选择器

## 1. 纯函数

- [x] 1.1 `utils/variablePicker.ts`：`buildPickerTree`（嵌套对象 → 树节点，数组元素显示为 `[n]`）、`pickerLeaves`、`searchPickerLeaves`（路径模糊 / 可选值匹配 / 上限）
- [x] 1.2 `utils/placeholder.ts`：`SHOW_ALL_LABEL`、`replacePathAt`（从 `${` 之后整段替换为完整路径，已有 `}` 不重复补）
- [x] 1.3 `variablePicker.test.ts`（7 条）+ `placeholder.test.ts` 补 `replacePathAt` 用例

## 2. 补全源

- [x] 2.1 `placeholderCompletion` 新增可选 `onShowAll`；命中时在候选最前面 `unshift`「展示全部变量…」，`apply` 只回调不插入文本
- [x] 2.2 `placeholderContentStart`：从片段起点回溯到 `${` 之后，作为插入区间起点
- [x] 2.3 无候选但存在 `onShowAll` 时仍返回该入口

## 3. 交互

- [x] 3.1 `components/common/VariablePickerDialog.vue`：变量树（叶子可点、对象/数组仅展开）、搜索（路径 / 值）、扁平结果列表、叶子数量、环境名、底部说明
- [x] 3.2 `PlaceholderEditor` 接入（只读/禁用不启用）+ `CodeViewer` 接入（仅 `editable`）
- [x] 3.3 `PlaceholderInput` 接入：候选首项为特殊项，选中打开弹窗，插入后用 `replacePathAt` 回填并恢复光标
- [x] 3.4 候选项样式：特殊项不显示类型徽标，改为说明文案

## 4. 验证

- [x] 4.1 `npx vitest run`（8 files / 110 tests 全绿）
- [x] 4.2 `npm run build` 通过；`read_lints` 零错误
- [x] 4.3 写入 `verification/`（test-cases.md / evidence.md / report.md）
- [ ] 4.4 部署后人工回归：`${` → 点「展示全部变量…」→ 搜索 → 点叶子 → 编辑器出现完整路径且自动闭合
