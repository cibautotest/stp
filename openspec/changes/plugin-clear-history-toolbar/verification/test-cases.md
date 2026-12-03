# 验收用例清单：plugin-clear-history-toolbar

静态校验：`node --check scripts/export-test-case.js`

## 扩展加载实测（Chromium `--load-extension` + Playwright）

| 编号 | 步骤 | 预期 |
|---|---|---|
| P1 | 加载未打包插件，读取 service worker 获取扩展 id | 扩展加载成功 |
| P2 | 打开 `chrome-extension://<id>/index.html` | `#midscene-clear-btn` 存在且文本为「清空」 |
| P3 | 读取按钮位置 | 父节点为 `#midscene-toolbar`，`getBoundingClientRect().top < 80`（面板顶部） |
| P4 | 检查旧入口 | `#midscene-clear-history-btn` 不存在 |
| P5 | 写入测试历史（两个项目的步骤日志 + 已生成指纹） | 写入成功 |
| P6 | 点击「清空」并确认 | 确认框文案为"确定清空插件的全部本地历史数据吗？" |
| P7 | 读取 `midscene_step_log` | `{}`（全项目清空并落盘） |
| P8 | 读取 `midscene_exported_steps` | `{}`（全项目清空并落盘） |
| P9 | 刷新页面后再读 `midscene_step_log` | `{}`（历史不复活） |

## 人工回归（用户自测）

| 编号 | 步骤 | 预期 |
|---|---|---|
| M1 | 登录插件 → 执行两条指令 → 点顶部「清空」→ 重开「导出步骤」 | 步骤列表为空、无「已生成」徽章 |
| M2 | 点「清空」后在选择取消 | 历史保持原样 |
| M3 | 清空后继续执行新指令 | 新步骤正常入日志（不受基线重设影响） |
