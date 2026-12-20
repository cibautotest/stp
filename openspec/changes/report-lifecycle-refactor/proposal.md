# 报告生命周期与测试计划报告重构

## 为什么改

现有报告只在执行结束后写入，无法展示未执行/启动中/执行中状态；`reports` 缺少执行人、执行方式、环境快照、起止时间；测试计划没有独立报告表，计划/批量/定时任务共用 `reports.type='BATCH'`；报告列表无法按环境、执行人、方式、状态筛选，也不支持改名与计划执行停止。

## 改什么

- `reports` 扩展字段并统一状态枚举 `pending / starting / running / success / error / cancel`；`reports.status` 为展示状态唯一事实源。
- 新增 `plan_reports` 表与 `/api/platform/plan-reports` 接口（列表、详情、关联用例报告、改名、停止执行、删除级联）。
- 执行开始前预创建报告（平台下发 `reportId`）；执行端新增 started 回调；终态回调/轮询/对账兜底收敛。
- 测试计划执行预创建计划报告与全部用例报告（`pending`），全部终态后收尾为 `completed`；支持停止执行置 `cancel`。
- 手动批量执行预创建 `BATCH` 合并报告，保留在用例报告列表展示。
- 用例报告支持环境/执行人/执行方式/状态筛选、改名、项目权限删除；前端菜单拆分“测试用例报告”和“测试计划报告”。

## 影响范围

后端 platform-service、execute-service、前端 Vue3、Flyway 迁移脚本 `V20261218__report_lifecycle.sql`；历史报告状态与可回填字段随迁移转换，旧混合 `BATCH` 报告标记为 `LEGACY_BATCH` 不再展示。
