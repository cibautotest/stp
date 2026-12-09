# 验收用例

## DB（数据库容器化与初始化）

| 编号 | 场景 | 步骤 | 预期 | 结果 |
|---|---|---|---|---|
| DB-01 | 容器启动 | `cd docker; docker compose up -d` | 容器 `stp-mysql` 进入 healthy；网络 `stp_default`、卷 `stp-mysql-data`；无 orphan 警告 | 通过 |
| DB-02 | 从零初始化 | 空库执行 `node docker/init-db.js` | exit 0；13 张表；31 项结构校验通过；跳过 5 条已存在语句 | 通过 |
| DB-03 | 幂等 | 再次执行 `node docker/init-db.js` | 输出 `schema already complete, skip.`，exit 0 | 通过 |
| DB-04 | 半初始化修复 | 仅执行 `init.sql` 后运行 `init-db.js` | 补全缺失表/列，exit 0 | 通过 |
| DB-05 | bat 容器运行中 | 截取 bat 数据库段执行 | `[OK] MySQL 已就绪` → init-db skip → 继续 | 通过 |
| DB-06 | bat 容器已停止 | `docker stop stp-mysql` 后执行 | 自动 `docker compose up` → 等待就绪（最多 20 次）→ 继续 | 通过 |
| DB-07 | bat 编码 | 按 GBK 解码读取 `start-platform.bat` | 中文正常、无 BOM | 通过 |
| DB-08 | 隔离性 | 核对 Dify 容器 | 15 个 `docker-*` 容器不受影响 | 通过 |
| DB-09 | bat JDK 探测 | 无 `D:\jdk-11`、有 `JAVA_HOME` 的机器上截取探测块执行 | `MVN_ENFORCER_FLAG=-Denforcer.skip`；三处 mvn 命令带该标志 | 通过 |

覆盖代码：`docker/init-db.js`（`mergeSql` / `verifySchema`）、`start-platform.bat:24-36,68-138`、`sql/V20260827__api_exchange_execution_request_unique.sql`。

## 引擎（资源治理）

| 编号 | 场景 | 步骤 | 预期 | 结果 |
|---|---|---|---|---|
| ENG-01 | 启动段失败后 Chrome 不残留 | `POST /execute/async`，`targetUrl=http://`（非法 URL，进入 AI 前失败） | 状态 failed；执行前后引擎专属 Chrome 进程数不变 | 通过 |
| ENG-02 | 执行超时后 Chrome 被关闭 | 本地 3999 端口只接受连接不响应；`timeout=8000` | +4s 时 Chrome 进程 >0；约 8s 后状态 failed、错误 `ERR_ABORTED`；之后 Chrome 进程回到 0；日志出现"执行超时，正在关闭浏览器并取消任务" | 通过 |
| ENG-03 | 启动清理残留 | 预置 `midscene_run/{cache,dump,downloads}`、`_tmp_x`、`midscene_run/report/x.txt` 后启动引擎 | 前四类被删除；`report/x.txt` 保留 | 通过 |
| ENG-04 | 日志按天滚动 | 启动引擎并产生日志 | 生成 `logs/execute-service-YYYY-MM-DD.log`，同时 stdout 有输出 | 通过 |
| ENG-05 | 日志保留清理 | 预置 `logs/execute-service-2000-01-01.log`（mtime 30 天前）后启动 | 文件被删除 | 通过 |
| ENG-06 | 单元测试 | `vitest run` | `tests/runtime-cleanup.test.ts`（4）、`tests/browser-registry.test.ts`（4）、`tests/logger.test.ts`（4）、既有 `tests/yaml-runner.test.ts`（6）全部通过 | 通过（18/18） |
| ENG-07 | 类型检查 | `tsc --noEmit` | 0 错误 | 通过 |
| 未验证 | 优雅退出信号 | Windows 下 `process.kill` 不触发 SIGINT/SIGTERM 处理器 | 需在真实控制台 Ctrl+C 验证 | 未验证 |

## 后端（日志降噪）

| 编号 | 场景 | 预期 | 结果 |
|---|---|---|---|
| LOG-01 | INFO 级别下发起普通请求 | 不再出现 `[Platform Request In/Body/Response]`；DEBUG 级别可恢复 | 代码已改，未启动服务实测 |
| LOG-02 | 状态轮询 | 仅存在 RUNNING 记录时打印（核实原逻辑已满足） | 无需改动 |
| LOG-03 | 编译 | `mvn compile` 通过（JDK 17 + `-Denforcer.skip`） | 通过 |

## 启动（启动超时与运行中无法登录，2026-12-09）

| 编号 | 场景 | 步骤 | 预期 | 结果 |
|---|---|---|---|---|
| START-01 | 残留进程清理 | 在已有进程占用 3000 / 3001 / 8080 / 8081 / 8761 的情况下运行 `start-platform.bat` | 启动前这些进程被结束，各服务正常启动，不报端口被占用 | 通过（完整运行 bat 约 42 秒全部就绪） |
| START-02 | 文件日志 | 服务启动并产生日志后查看 `backend/platform-service/logs/platform-service.log` | 文件存在并持续写入，含 trace id 字段 | 通过 |
| START-03 | 启动超时提示 | 人为让 8081 起不来，等待 bat 超时 | 窗口打印文件日志末 40 行 | 未验证（本次只改了路径文本，没有重新触发超时） |
| START-04 | 服务健康 | `GET :8081/actuator/health`、`GET :3001/health` | 均返回 200 | 通过 |
| START-05 | 登录链路 | 经 8081、8080、3000 三条链路登录 | 均返回 200 | 通过（修复后当次实测；本次复核只做了健康检查） |
| START-06 | 空闲后数据库连接 | 服务空闲一段时间后发起请求 | 连接可用，不出现 `Communications link failure` | 未验证（没有做长时间空闲后的复测） |
