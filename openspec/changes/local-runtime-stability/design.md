# 设计

## 1. 数据库容器化

- 编排放 `docker/docker-compose.yml`，镜像 `mysql:8.0`，参数与 `start-platform.bat` / `application.yml` 对齐：`root/cib@1234`、3306、`uitest`、`utf8mb4`。
- **决策：显式 `name: stp`**。本机存在其它名为 `docker` 的目录（Dify）的 compose 项目，目录名推导的项目名会与之碰撞，compose 将对方容器识别为 orphan，`--remove-orphans` 可能误删。数据卷同样显式命名 `stp-mysql-data`。
- 容器日志限制 `max-size 10m × 3`，避免容器日志本身无限增长。

## 2. 幂等初始化（`docker/init-db.js`）

- **决策：以"结构校验"而非"表数量"作为已初始化依据**。原逻辑 `COUNT(tables) > 0` 会把中断后的半初始化误判为完成。
- 执行方式：合并 `init.sql + V*.sql`，通过 **stdin** 喂给 `mysql --force`。
  - 实测 `mysql -e "source file"` 即使带 `--force`，遇首个错误后即停止读取后续语句；stdin 模式下 `--force` 才逐条跳过。
  - 仅忽略"已存在"类错误码 1050/1060/1061/1091，其余错误原样抛出并非 0 退出。
- 执行后按清单校验 13 张表 + 18 个关键列 + 1 个唯一索引，缺任一即失败。
- 执行通道：优先 `docker exec` 容器 `stp-mysql`；无 docker 时回退本机 `mysql.exe`。

## 3. `V20260827` 幂等化

原脚本无条件 `DROP INDEX uk_api_exchange_request`（不存在）并 `ADD UNIQUE KEY uk_api_exchange_execution_request`（`V20260822` 建表已含）。改为存储过程按 `information_schema.STATISTICS` 判断后再操作。

## 4. 执行引擎资源治理（见 tasks.md 2.x）

- 浏览器 `launch → newContext → 登录阶段` 纳入 `try/finally`，任何一步失败都关闭浏览器。
- 执行超时触发时同步关闭浏览器并释放取消信号；进程退出（SIGINT/SIGTERM）时关闭全部在册浏览器。
- 启动时清理上次残留的 `midscene_run/{cache,dump,downloads}` 与 `_tmp_*`；日志文件按天滚动并限制保留天数。

## 5. 日志降噪（见 tasks.md 3.x）

- `HttpRequestLoggingFilter` 的三条 INFO 改为 DEBUG（内容仍可通过日志级别开启，不删除能力）。
- `ExecutionStatusSyncService` 仅在存在 RUNNING 记录时打印。

## 6. bat 的 JDK 自动探测

- 原脚本写死 `JAVA_HOME=D:\jdk-11`；在没有 D 盘 / 未装 JDK 11 的机器上 Maven 直接报 `JAVA_HOME is not defined correctly`，服务无法启动。
- 现改为：存在 `D:\jdk-11\bin\java.exe` 则使用；否则回退到环境变量 `JAVA_HOME`，并给三处 `mvn spring-boot:run` 追加 `-Denforcer.skip`（enforcer 要求 `[11,12)`）。
- 本机实测 JDK 17 + 跳过 enforcer 时三个模块 `mvn compile` 通过。**服务器部署仍应使用 JDK 11**，本回退仅用于本地开发。

## 7. 日志按天滚动与 pino 配置修正

- `DailyLogStream`：写入时按本地日期选择 `logs/execute-service-YYYY-MM-DD.log`，跨天自动切换；`pruneOldLogs` 在启动时删除超过 `LOG_MAX_AGE_DAYS`（默认 7）的旧文件。
- 实测发现 pino **只认第二参数** `pino(opts, stream)`：原代码的 `streams: [...]` 与开发模式的 `transport` 之外的文件输出均被静默忽略，非开发模式实际只写 stdout。现改为 `pino(baseOptions, pino.multistream([...]))`。

## 8. 启动超时与运行中无法登录（见 tasks.md 4.x）

- **现象**：`start-platform.bat` 报「Platform Service :8081 超时」；以及服务运行一段时间后无法登录、重启也起不来。
- **排查结论**：用户那次的输出只在 cmd 窗口里，没有落盘，无法还原当时的具体报错。前一天的平台日志里有 `Communications link failure` 与 `connection disabled`，说明数据库连接在空闲后被断开；本机 MySQL 由 Docker 容器提供，端口转发会回收长时间空闲的连接。
- **处理**（都是提高可诊断性与连接可靠性的加固，不是已定位到唯一根因的修复）：
  - bat 在启动前清理占用服务端口的残留进程，避免端口被占导致服务起不来；
  - platform-service 的日志同时写入文件，之后启动失败可以直接看文件；
  - 启动超时时把文件日志末 40 行打印到窗口；
  - Druid 开启 `test-on-borrow`，取连接时先校验可用，坏连接不会被业务请求拿到。本地规模下每次取连接多一次校验的开销可以接受。
- **日志文件位置**：bat 在 `backend` 目录下执行 `mvn -pl platform-service spring-boot:run`，日志实际落在 `backend/platform-service/logs/platform-service.log`。
- **Logback 注意**：平台的日志格式里用了 SkyWalking 的 `%tid`，文件输出必须使用 `TraceIdPatternLogbackLayout`，用普通编码器会报 Logback 配置错误，服务起不来。

## 风险与回滚

- 初始化脚本对"已存在"类错误放行，依赖执行后结构校验兜底；校验清单需随新增迁移同步维护（新增 V 脚本时追加一行）。
- 容器方案仅用于本地开发，服务器部署流程（`stp-deploy`）不受影响。
