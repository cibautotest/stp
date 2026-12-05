# Tasks: site-wide-ui-refresh

状态：UI 基础完成，逐页重构未开始。checkbox 是进度追踪的唯一事实源。

## 准备

- [x] 0. 旧版截图基线（`verification/baseline/`，14 页面 × 6 分辨率）

## UI 基础

- [x] 1. 设计变量落地到 Element Plus 主题变量（`--el-*`）
- [x] 2. 侧边栏 / 顶栏重构（自动折叠、按断点收起）
- [x] 3. 登录页重构
- [x] 4. 基础组件外观统一（button / dialog / table / select / tabs、弹窗宽度、空状态）

## 逐页重构（不含创建、详情、用例列表三个页面）

- [x] 5. 首页（含定时任务看板；6 档分辨率截图在 `verification/p3-pages/`）
- [x] 6. 测试计划 / 定时任务（含批量执行进度弹窗；6 档分辨率截图在 `verification/p3-pages/`）
- [x] 7. 报告中心（列表 + 原生报告 / 接口记录 / 根因分析抽屉；6 档分辨率截图在 `verification/p3-pages/`）
- [x] 8. 环境配置相关弹窗（环境编辑器随项目设置页完成，截图在 `verification/p3-pages/`；旧的参数化弹窗已由 `case-detail-run-log` 移除，不再存在）
- [ ] 9. 插件中心 / 故障模拟
- [ ] 10. 项目设置 / 个人设置 / 参数配置 / 用户管理

## 验收

- [ ] 11. 6 档分辨率逐页截图，与基线对照
- [ ] 12. `npm run type-check`、`npm test`、`npm run build` 通过
- [ ] 13. verification/ 三件套齐全
