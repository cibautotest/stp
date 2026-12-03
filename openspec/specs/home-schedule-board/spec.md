# home-schedule-board Specification

## Purpose
定义首页「执行中的定时任务」看板窗口的数据口径、展示内容与刷新行为。

## Requirements

### Requirement: 首页定时任务看板

首页 SHALL 在统计卡下方、图表上方提供常驻卡片「执行中的定时任务」，数据来自单个聚合接口 `GET /api/platform/schedule-tasks/overview`，包含三段：

1. `running[]`：`status=RUNNING` 的运行实例（任务名、类型、项目名、batch_id、实时成功/失败/总数、开始时间）；
2. `recentFailed[]`：最近 24h 的 `FAILED` 与 `SKIPPED` 实例（`SKIPPED` 文案为「因上一轮未结束跳过」）；
3. `upcoming[]`：最多 3 条启用任务的下一次触发时间。

卡片 MUST 常驻显示（无数据时显示空态文案 + 下次待执行时间），MUST NOT 因无数据而隐藏。

#### Scenario: 定时任务执行中
- **WHEN** 存在 RUNNING 运行实例，批次已完成 6/10 条（4 成功、2 失败）
- **THEN** 卡片显示进度条 60%、`4 成功 / 2 失败`、开始时间与已耗时

#### Scenario: 无执行中任务
- **WHEN** 没有任何 RUNNING 实例
- **THEN** 卡片显示「当前没有执行中的定时任务」并列出下一次待执行时间

#### Scenario: 最近失败可见
- **WHEN** 30 分钟前有一次定时运行为 FAILED
- **THEN** 卡片「最近失败」行显示任务名、失败时间与失败原因摘要，可点开批次进度

### Requirement: 看板交互与刷新

卡片 SHALL 每 10s 轮询接口，且仅当首页挂载时轮询，离开路由 MUST 清除定时器。卡片 SHALL 支持「查看进度」（打开既有批次进度弹窗 `BatchProgressDialog`）与「查看任务」（跳转 `/schedule-tasks`）。

#### Scenario: 打开进度
- **WHEN** 用户点击某运行实例的「查看进度」
- **THEN** 弹出批次进度弹窗，展示该 batchId 的用例级状态

#### Scenario: 离开首页停止轮询
- **WHEN** 用户从首页导航到其他页面
- **THEN** 轮询定时器被清除，不再请求 overview 接口

### Requirement: 看板不混入非定时执行

看板 SHALL 仅展示由定时任务产生的运行实例，MUST NOT 展示用户手动发起的普通批量执行（手动批量执行沿用其自有进度弹窗）。

#### Scenario: 手动批量执行不出现
- **WHEN** 用户在用例管理页手动批量执行 3 条用例
- **THEN** 首页定时任务卡片不出现该批次
