# 验证证据：变量全景选择器

验证时间：2026-12-02 / 环境：本机 Windows + Node 18+

## 1. 单元测试

```
npx vitest run
  Test Files  8 passed (8)
       Tests  110 passed (110)
```

新增 / 补充：

- `src/utils/variablePicker.test.ts`（7 条）：树构建（数组下标 key、null → "null" 文本）、顶层非对象兜底、叶子扁平化顺序、路径模糊搜索、值搜索开关、结果上限
- `src/utils/placeholder.test.ts` 新增 `replacePathAt`：整段替换 + 光标位置、无右括号自动补、不在占位符内返回 null

## 2. 构建与静态检查

```
npm run build   → ✓ built in 21.27s
read_lints      → components/code、VariablePickerDialog.vue、PlaceholderInput.vue、variablePicker.ts 零错误
```

构建期间修正一处问题：`CodeViewer.vue` 的插入模板字符串被 PowerShell 变量插值破坏（`${path}}` → 空），已在文件内改回 `` `${path}}` `` 后构建通过。

## 3. 插入区间的关键验证（单测覆盖）

```
输入 "输入 ${贷款[0].贷}"，光标在末尾，选 "贷款[0].贷款编号"
→ "输入 ${贷款[0].贷款编号}"，caret = 15（紧跟在 } 之后）
```

若用补全片段区间（`.贷` 起点）替换，会拼成 `${贷款[0].贷款[0].贷款编号`，这是本设计 D2 要规避的核心问题。

## 4. 未覆盖项

- **UI 交互未做自动化**：下拉首项展示、弹窗树的展开/收起、搜索态与浏览态切换、单行输入框回填光标位置，均需部署后人工点一遍。
- 未在真实大环境（接近 500 叶子）下测过树渲染性能，设计已按"默认只展开顶层 + 搜索走扁平列表（上限 200）"兜底。
