# Proposal: execution-polling-unify

## 为什么改

前端有三处各自实现的执行状态轮询，规则互不一致：

| 位置 | 终态 | 单次请求失败 | 超时 | 请求方式 |
|---|---|---|---|---|
| 创建页 · 调试（`handleDebug`） | completed / failed / cancelled | 立即整体失败 | 100 次 | 循环 + setTimeout |
| 创建页 · 创建并执行（`store.runCaseAsync`） | completed / failed | 立即判为网络错误 | 100 次 | 循环 + setTimeout |
| 详情页 · 执行（`startPolling`） | completed / failed | 忽略 | 100 次 | setInterval |

由此带来四个实际问题：

1. **不认 `cancelled` 终态**：详情页和创建并执行只把 `completed` / `failed` 当结束，状态接口一旦返回 `cancelled` 会空轮询到 5 分钟超时。（说明：详情页目前没有取消入口，引擎只对仍在队列中的任务取消成功，所以现实中较少触发；本项属于规则完整性，现实影响小于下面三项）
2. **错误提示刷屏**：轮询走全局拦截器，执行机返回 502 或任务已过期（404）时，每 3 秒弹一次全局错误提示
3. **任务已过期被当成网络故障**：平台在任务不存在时返回 404 并带明确文案（"执行任务不存在或已过期（执行机可能已重启）"），现有实现要么忽略要么报"请检查执行服务是否运行"，误导排障方向
4. **详情页请求会重叠**：`setInterval` 不等上一次返回，单次请求超过 3 秒时并发多个在途请求

详情页运行日志（后续变更）要在同一处接入引擎实时进度流，需要一份可复用、可测试的轮询实现作为落点。

## 改什么

- 新增统一轮询核心 `utils/executionPolling.ts`（纯函数，不依赖请求库）与组件封装 `composables/useExecutionPoller.ts`
- 三处调用方改为使用统一实现，各自的提示文案与后续动作保持不变
- 新增 `api/cases.ts` 的 `getExecutionStatus`，轮询期间不弹全局错误提示

## 影响范围

- 仅前端：`stores/cases.ts`、`views/detail/index.vue`、`views/create/index.vue`、`api/cases.ts`
- 无后端、引擎、插件、数据库改动

## 不做什么

- 批量执行进度弹窗（`BatchProgressDialog.vue`，轮询的是批量进度接口）与定时任务看板（`ScheduledTaskBoard.vue`，10 秒刷新列表）不是执行状态轮询，不并入
- Chrome 插件的导出流程有自己的轮询，插件是无构建的原生 JS，无法复用 TS 模块，本变更不动
- 不引入 WebSocket / SSE（详情页实时进度流是后续变更）
