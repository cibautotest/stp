# 验收用例：变量全景选择器

| # | 场景 | 步骤 / 输入 | 预期 | 覆盖点 | 代码位置 |
|---|---|---|---|---|---|
| T1 | 树结构构建 | `{baseUrl, 贷款:[{贷款编号,主贷人:{姓名}},{…}], 备注:null}` | 顶层 3 项；`贷款` 为 array，子节点 key 为 `[0]`/`[1]`；路径拼接为 `贷款[1].贷款编号`；`null` 显示为 `"null"` | 树构建 | `variablePicker.buildPickerTree` |
| T2 | 顶层非对象 | `null` / 数组 | 返回空数组 | 兜底 | 同上 |
| T3 | 叶子扁平化 | 同上树 | 按树顺序返回 6 个叶子路径 | 叶子枚举 | `variablePicker.pickerLeaves` |
| T4 | 路径搜索 | 关键字 `baseurl` / `主贷人` | 大小写不敏感命中；返回对应叶子 | 搜索 | `variablePicker.searchPickerLeaves` |
| T5 | 路径+值同时搜索 | `1212` | 直接返回 `贷款[0].贷款编号`（无需开关） | 搜索 | 同上 |
| T6 | 结果上限 | `贷款` + limit=2 | 只返回 2 条 | 性能保护 | 同上 |
| T6b | 路径命中优先 | 关键字同时命中路径与值 | 路径命中的叶子排在前面 | 排序 | 同上 |
| T7 | 整段替换 | `输入 ${贷款[0].贷}`，光标在末尾，选 `贷款[0].贷款编号` | `输入 ${贷款[0].贷款编号}`，光标在 `}` 之后 | 插入区间 | `placeholder.replacePathAt` |
| T8 | 无右括号 | `输入 ${`，光标末尾，选 `baseUrl` | `输入 ${baseUrl}` | 自动闭合 | 同上 |
| T9 | 不在占位符内 | `无占位符`，光标 4 | 返回 null（不修改） | 防御 | 同上 |
| T10 | 联想首项 | 编辑器输入 `${`（有变量树） | 下拉第一项为「展示全部变量…」，带说明"打开全景变量树…" | 入口 | `placeholderCompletion` + `SHOW_ALL_LABEL` |
| T11 | 只读编辑器 | 详情页 YAML 只读预览输入 `${` | 无该入口 | 只读限制 | `PlaceholderEditor` / `CodeViewer` 传参 |
| T12 | 点击对象节点 | 选择器里点 `主贷人` | 仅展开/收起，不关闭弹窗、不插入 | 只能选叶子 | `VariablePickerDialog.onNodeClick` |
| T13 | 点击叶子 | 点 `贷款[1].主贷人.姓名` | 弹窗关闭，编辑器得到 `${贷款[1].主贷人.姓名}` | 插入 | `VariablePickerDialog.pick` → `onPickPath` |
| T14 | 单行输入框入口 | 测试地址输入 `${` | 首项同为「展示全部变量…」；选叶子后回填并定位光标 | 输入框一致 | `PlaceholderInput` |
| T15 | 密码框 | 登录密码输入框 | 不启用联想，无入口 | 现状保持 | `PlaceholderInput.suggestOn` |

单测落点：`frontend/src/utils/variablePicker.test.ts`(7)、`placeholder.test.ts`（新增 `replacePathAt` 1 条）。
