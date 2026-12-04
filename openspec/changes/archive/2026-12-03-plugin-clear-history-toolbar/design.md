# Design: 插件顶部「清空」按钮

## UI 位置

`index.html` 的 `#midscene-toolbar`（侧边栏顶部固定工具栏）：

```
[测试用例可视化插件 v1.92] [?] [随机数] [清空] [登出] [导出步骤]
```

- 新增 `#midscene-clear-btn`：白底红字红边（`#dc2626` / `#fca5a1`），hover `#fef2f2`，与「登出」同一视觉层级（破坏性操作）。
- 移除导出弹窗 `.midscene-step-list-title` 内的 `#midscene-clear-history-btn` 及对应 CSS（含深色主题下的同名规则）。

## 清空逻辑（scripts/export-test-case.js）

```js
function handleClearHistory() {
  confirm('确定清空插件的全部本地历史数据吗？…')
  writeStepLogAll({});                              // 1) 步骤日志：全项目清空并落盘
  localStorage.setItem(EXPORTED_KEY, '{}');         // 2) 已生成指纹：全项目清空并落盘
  _lastSeenBubbleText = 最后一条 user bubble 文本   // 3) 重新基线，页面遗留内容不会被重新记录
  _baselineFailSigs  = snapshotFailSigs()
  _lastSettleText = ''; _stableCount = 0
  clearTimeout(_settleTimer)
  renderStepList([])                                // 4) 同步清空弹窗列表与计数
}
```

要点：

- **必须写回 localStorage**：只 `renderStepList([])` 是"仅清空页面内容"，重开面板/刷新即复活，本次改为落盘覆盖。
- **全项目维度**：按钮在全局工具栏，不隶属于某个项目；同时避免按钮所在上下文（`midscene_project_id`）与弹窗选中项目不一致导致清错对象。
- **重新基线而非重置空串**：把 `_lastSeenBubbleText` 设为页面当前最后一条指令，既不会把旧指令重新记入日志，也不影响后续新指令记录。
- `_handledErrBlockKeys` 保留（旧错误块继续视为已处理），避免清空后旧错误被误判为新一轮失败。
- 事件绑定沿用 `bindOnce(..., 'stpClear', 'click', handleClearHistory)`，只是取 id 改为 `midscene-clear-btn`。
- 删掉已无引用的 `clearStepLog(projectId)`（原仅被旧实现调用）。

## 存储键（未变）

| 键 | 内容 |
|---|---|
| `midscene_step_log` | `{ "<projectId>": [{text,status,ts}] }` |
| `midscene_exported_steps` | `{ "<projectId>": [{text,cases:[{name,id,ts}]}] }` |
