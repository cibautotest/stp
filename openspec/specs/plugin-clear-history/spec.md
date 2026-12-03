# plugin-clear-history Specification

## Purpose
TBD - created by archiving change plugin-clear-history-toolbar. Update Purpose after archive.

## Requirements

### Requirement: 清空入口位于侧边栏面板顶部

插件 SHALL 在侧边栏顶部工具栏提供「清空」按钮，不依赖打开导出弹窗即可操作。

#### Scenario: 打开侧边栏即可见
- **WHEN** 用户打开插件侧边栏（已登录）
- **THEN** 顶部工具栏 SHALL 展示「清空」按钮（与「随机数」「导出步骤」同一行）
- **AND** 导出弹窗内 SHALL NOT 再出现「清空历史」按钮（单一入口）

### Requirement: 清空即清除本地历史数据

点击「清空」SHALL 清除插件持久化的历史数据，而不是仅清空页面展示内容。

#### Scenario: 确认后清空
- **WHEN** 用户点击「清空」并在确认框选择确定
- **THEN** `localStorage.midscene_step_log` SHALL 被写为 `{}`（所有项目步骤日志清空）
- **AND** `localStorage.midscene_exported_steps` SHALL 被写为 `{}`（所有项目"已生成用例"标记清空）
- **AND** 已打开的导出弹窗步骤列表与「已选择 N 个步骤」计数 SHALL 同步重置
- **AND** 刷新/重开侧边栏后历史数据 SHALL 保持为空（不复活）

#### Scenario: 取消
- **WHEN** 用户在确认框选择取消
- **THEN** 本地历史数据 SHALL 保持不变

#### Scenario: 不影响平台数据
- **WHEN** 清空完成
- **THEN** 平台上已同步的用例 SHALL 不受影响

### Requirement: 清空后录制基线重设

清空 SHALL 重置步骤记录器的内存基线，避免页面中遗留的对话被当作新步骤重新写入日志。

#### Scenario: 清空后无新指令
- **WHEN** 清空后页面未产生新的对话
- **THEN** 步骤日志 SHALL 保持为空（仅 DOM 变化不得把旧指令重新记入）
