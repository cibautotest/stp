# Tasks: plugin-clear-history-toolbar

- [x] 1. `index.html`：工具栏新增「清空」按钮（`#midscene-clear-btn`）+ 样式
- [x] 2. `index.html`：移除导出弹窗内旧「清空历史」按钮与相关死 CSS
- [x] 3. `scripts/export-test-case.js`：`handleClearHistory` 改为全量落盘清空（步骤日志 + 已生成指纹 + 基线重设 + 列表刷新）
- [x] 4. `scripts/export-test-case.js`：绑定按钮 id 改为 `midscene-clear-btn`；移除无引用的 `clearStepLog`
- [x] 5. `node --check scripts/export-test-case.js` 语法校验通过
- [x] 6. 加载真实扩展（Chromium `--load-extension`）实测：按钮在工具栏顶部、旧按钮已移除、点击后两个存储键均为 `{}`、刷新后不复活（8/8 PASS）
- [ ] 7. 插件目录重新打包/重新加载（待用户执行）
