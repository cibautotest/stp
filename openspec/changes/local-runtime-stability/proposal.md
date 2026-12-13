# 本地运行环境治理：MySQL 容器化 + 资源泄漏止血

## 为什么改

本地启动存在两类问题：

1. **数据库无编排**：`start-platform.bat` 只检测不启动 MySQL，依赖本机 `mysql.exe` 做初始化；客户端不存在时静默跳过，服务"能起来但缺表"。`init.sql` 被原地维护，与 `V*.sql` 存在重复列/重复索引，合并执行中途报错即停，造成"半初始化"。
2. **资源持续占用**：执行引擎浏览器进程在异常路径泄漏（内存持续增长）；`midscene_run/`、日志只增不删（磁盘持续增长）；请求日志全量打印制造噪声。

## 改什么

- 新增 `docker/docker-compose.yml`（MySQL 8.0，独立 compose 项目名 `stp`）与 `docker/init-db.js`（幂等初始化 + 结构校验）。
- `start-platform.bat` 数据库段改为：容器未运行自动拉起 → 等待就绪 → 调用 `init-db.js`。
- 修复 `V20260827` 为幂等写法。
- 执行引擎：浏览器启动段纳入 try/finally；超时/退出时强制关闭浏览器；启动时清理运行态残留；日志按天滚动。
- 后端：请求日志降 DEBUG；状态轮询无记录时不打日志。

## 影响范围

- `docker/`（新增）、`start-platform.bat`、`sql/V20260827__*.sql`
- `execute-service/src/core/{yaml-runner,code-runner,worker}.ts`、`src/utils/logger.ts`、`src/index.ts`
- `backend/.../config/HttpRequestLoggingFilter.java`、`service/ExecutionStatusSyncService.java`
- 不涉及业务行为与接口契约变更；服务器部署不受影响（服务器 MySQL 不变）。
