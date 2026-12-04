# 验收报告：变量全景选择器

**结论：通过（含 1 项未覆盖：UI 交互人工回归）**

## 交付内容

| 位置 | 变更 |
|---|---|
| `utils/variablePicker.ts`（新增） | `buildPickerTree` / `pickerLeaves` / `searchPickerLeaves` |
| `components/common/VariablePickerDialog.vue`（新增） | 变量树浏览 + 路径/值搜索 + 扁平结果列表，只允许插入叶子 |
| `components/code/placeholder-extension.ts` | `placeholderCompletion` 新增 `onShowAll`、`placeholderContentStart`、联想首项「展示全部变量…」 |
| `components/code/PlaceholderEditor.vue` / `CodeViewer.vue` | 接入弹窗与插入区间（只读/非 editable 不启用） |
| `components/common/PlaceholderInput.vue` | 单行输入框同样入口 + `replacePathAt` 回填 |
| `utils/placeholder.ts` | `SHOW_ALL_LABEL`、`replacePathAt` |

## 验收结论

| 项 | 结论 | 依据 |
|---|---|---|
| 树构建 / 叶子枚举 / 搜索 | 通过 | `variablePicker.test.ts` 7 条 |
| 整段替换与光标定位 | 通过 | `placeholder.test.ts` 新增用例 |
| 前端全量单测 | 通过 | 8 files / 110 tests |
| 构建 | 通过 | ✓ built in 21.27s |
| 静态检查 | 通过 | `read_lints` 零错误 |
| 只读态不提供入口 | 代码保证、未人工验证 | `onShowAll` 仅在非只读时传入 |
| UI 交互 | **未覆盖** | 需部署后人工点验 |

## 风险与后续

- 未在接近上限（500 叶子）的环境下验证树渲染；已用"默认只展开顶层 + 搜索结果上限 200"控制。
- 搜索仅匹配叶子；要找"某对象下有哪些字段"需清空关键字用树浏览。
- 该选择器只做"插入"，不做变量编辑；变量本身仍在环境编辑器维护。
