# 验证证据：plugin-clear-history-toolbar

## 1. 语法校验

```
node --check scripts/export-test-case.js
CHECK_EXIT=0
```

## 2. 扩展加载实测（2026-11-25，Chromium 1255 `--load-extension`）

```
PASS 扩展加载成功 | fjkbdckhlochejajecbpmlebaamidnch
PASS 工具栏存在「清空」按钮 | {"text":"清空","top":6,"parent":"midscene-toolbar"}
PASS 按钮位于面板顶部（工具栏内） | top=6
PASS 导出弹窗内旧的「清空历史」按钮已移除
PASS 测试数据写入
[dialog] 确定清空插件的全部本地历史数据吗？
PASS 点击清空后步骤日志已落盘清空 | {}
PASS 点击清空后已生成指纹已落盘清空 | {}
PASS 刷新页面后历史不会复活 | {}
```

截图：`logs/verify-plugin-toolbar.png`（工具栏：随机数 | 清空 | 导出步骤）。

> 说明：实测环境未登录，登录遮罩会盖住工具栏，脚本通过 `button.click()` 直接触发已绑定的 click 处理器（与真实点击同一事件通道）；遮罩隐藏后截图确认按钮位于面板顶部。

## 3. 代码位置

| 文件 | 行 | 内容 |
|---|---|---|
| `index.html` | 1062 | 工具栏「清空」按钮 |
| `index.html` | 90-108 | `#midscene-clear-btn` 样式 |
| `index.html` | 1149-1152 | 弹窗步骤列表标题（旧按钮已移除） |
| `scripts/export-test-case.js` | 995 起 | `handleClearHistory` 全量落盘清空 |
| `scripts/export-test-case.js` | 1828 | 事件绑定 `midscene-clear-btn` |

## 4. 未验证项

- 插件目录重新打包/重新加载后的真实侧边栏回归（M1-M3，待用户执行）；
- 登录态下真实点击（本次以程序化 click 覆盖同一处理器）。
