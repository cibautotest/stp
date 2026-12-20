# 验收报告：项目执行方式优先于个人执行机地址

结论：**通过**。

- 行为变更：`ExecutionDispatcher.resolveRoute` 改为项目 `execution_mode` 优先（PLATFORM/LOCAL 均覆盖个人执行机地址），项目未设置时回退个人执行机地址；本地链路地址解析"用户级 > 项目级"保持不变。
- 单测：`ExecutionDispatcherTest` 12/12 通过；后端全量 441 条通过，0 失败。
- API 实测：有个人执行机地址的 sysadmin 在 PLATFORM 项目下执行，得到平台节点链路的 PENDING 账本与 QUEUED 作业，未调用本地执行机；测试数据已清理。
- 前端：项目设置页文案同步，`ReadLints` 无诊断。
- 文档：部署使用说明、实施进度汇报、旧变更 design 修订注记已同步。

部署提示：本变更为后端 Java 代码 + 前端文案，需重新打包 platform-service jar 并构建前端 dist。
