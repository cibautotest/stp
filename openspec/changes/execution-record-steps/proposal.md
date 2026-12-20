# 执行记录（步骤级进度与截图回看）

## 为什么改

用例执行已支持无头与平台节点（容器）方式，执行完成前测试人员只能看到整体状态，无法得知执行到哪一步、每次失败卡在哪一步；用例列表/详情页的"执行中"状态也仅靠页面内局部变量维护，离开页面再回来即丢失。

## 改什么

1. 执行引擎按步骤上报执行计划与每步结束状态 + JPEG 截图（HTTP 内部接口，令牌校验）；不依赖 Kafka。
2. 平台新增 `report_step` 表与 `test_cases.last_report_id` 字段，落步骤元数据与截图文件，提供步骤查询/截图读取接口。
3. 新增执行记录面板：报告详情「执行记录」页签、计划报告用例报告「查看记录」、用例列表「查看测试记录」抽屉。
4. 用例列表移除「执行」按钮；用例详情按 `last_report_id` 对应报告状态恢复「执行中」，并在执行中提供「停止」；点击执行成功后自动打开一次执行记录抽屉。
5. 新增 `POST /api/platform/reports/{reportId}/cancel`：平台节点走作业取消，本地执行机转发引擎取消；补齐引擎取消链路（注册 AbortController、关闭浏览器打断当前步骤）。
6. `last_report_id` 覆盖单条执行、创建即执行、批量（含定时批量）；测试计划执行的报告不写入，计划记录查看与停止在计划报告侧完成。
7. 后续交互优化：用例详情执行记录顶部展示所属测试报告名称并可跳转报告详情（报告中心按 `reportId` 自动打开详情）；「回到实时」按钮移至步骤列表顶部突出显示；移除旧文本执行日志（列表/详情底部 `ExecutionTerminal`、`useExecutionRunLog`、执行引擎 SSE/WS 推送端点与网关/开发代理路由）。

## 影响范围

- `execute-service/`：步骤计划/上报/截图、YAML 任务逐步执行、登录阶段逐步执行、CODE 步骤行号映射、取消修复。
- `backend/platform-service/`：Flyway 迁移、`report_step` 实体/Mapper/Service/Controller、内部上报接口、报告取消接口、用例响应 `lastReportId/lastReportStatus`、报告删除清理。
- `frontend/`：公共 `ExecutionStepsPanel`、报告/计划报告/用例列表/用例详情接入、轮询与状态恢复。
- 部署：新增 Flyway 脚本、platform-service jar、前端 dist、execute-service dist 与执行镜像重建发布。
