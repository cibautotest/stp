# Tasks: 项目执行方式优先于个人执行机地址

- [x] 1. 调整 `ExecutionDispatcher.resolveRoute`：项目执行方式优先，项目未设置时回退个人执行机地址；更新类注释与方法注释
- [x] 2. 更新 `ExecutionDispatcherTest`：平台节点覆盖个人地址、本地执行机走本地、项目未设置回退个人地址、无个人地址走平台节点等判定矩阵（12 条）
- [x] 3. 后端编译与全量单测通过（441 条，0 失败）
- [x] 4. 前端项目设置页"执行方式"说明文案同步，`ReadLints` 无诊断
- [x] 5. 临时实例 API 实测：sysadmin（有个人执行机地址）在平台节点项目执行 → 入平台作业队列（PENDING + QUEUED），未请求本地执行机；测试数据已清理
- [x] 6. 文档同步：`docs/执行节点纳管-部署与使用说明.md`、`docs/执行节点纳管-实施进度汇报.md`、`managed-node-scheduling/design.md` 修订注记
