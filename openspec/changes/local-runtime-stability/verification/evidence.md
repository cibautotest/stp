# 验证证据

> 环境：Windows + Docker Desktop 29.8.2，Node v22.21.0，MySQL 8.0（容器），JDK 17.0.20.1（本机无 D 盘 / 无 JDK 11）。日期 2026-11-30。

## DB-01 容器启动

```
$ docker compose up -d          # (cd docker)
 Volume stp-mysql-data Creating
 Network stp_default Creating
 Container stp-mysql Started
exit=0

$ docker ps --filter name=stp-mysql --format "{{.Names}} | {{.Status}} | {{.Ports}}"
stp-mysql | Up 26 seconds (healthy) | 0.0.0.0:3306->3306/tcp, [::]:3306->3306/tcp

$ docker inspect stp-mysql --format '{{range .Mounts}}{{.Name}} {{end}}'
stp-mysql-data

$ Test-NetConnection 127.0.0.1 -Port 3306 -InformationLevel Quiet
True
```

发现并修复：首版未指定项目名，`docker compose up` 输出
`Found orphan containers (docker-api_websocket-1, docker-nginx-1, ...)`——与 Dify 的 compose 项目名 `docker` 碰撞。加 `name: stp` 后重建，警告消失。

## DB-02 从零初始化

```
$ node docker/init-db.js
[init-db] via docker container stp-mysql
[init-db] executed 22794 bytes, skipped 5 already-applied statement(s).
[init-db] OK: 13 tables, 31 structure checks passed.
init exit=0
```

skipped 5 = `init.sql` 已内置的 5 项（`test_cases.execution_mode`、`projects.traffic_tagging_enabled` / `api_exchange_kafka_enabled` / `skywalking_graphql_url`、`api_exchange` payload 六列）。

表清单：ai_config, api_exchange, case_directories, execution_record, login_methods, projects, reports, root_cause_analysis, test_cases, test_plan_cases, test_plans, user_projects, users（13）；`users=1`。

## DB-03 / DB-04 幂等与半初始化

```
$ node docker/init-db.js      # 结构完整时
[init-db] schema already complete, skip.
exit=0
```

首次手工 `mysql -e "source ..."` 在第 264 行中断（`ERROR 1060 Duplicate column name 'execution_mode'`），库中仅 10 张表。改用 `init-db.js` 后：`skipped 12 already-applied statement(s)` → `OK: 13 tables, 31 structure checks passed`。

关键实测：容器内 `mysql -e "source /tmp/x.sql" --force` 仅输出第一条 `ERROR 1050 ... case_directories already exists` 后即停止，后续语句未执行；改为 stdin 管道后才逐条跳过。

## DB-05 / DB-06 bat 数据库段

```
=== scene1: container running ===
  [OK] MySQL 已就绪，校验表结构...
  [init-db] schema already complete, skip.
  [TEST] DB BLOCK PASSED  exit=0
=== scene2: container stopped -> auto start ===
    容器 stp-mysql 未运行，正在启动...
   Container stp-mysql Started
    等待 MySQL 就绪（第 1/20 次）...
  [init-db] schema already complete, skip.
  [TEST] DB BLOCK PASSED  exit=0
final container state: running
```

## DB-07 bat 编码

两次补丁均按 GBK 写回、无 BOM：`written bytes=9675 bom=False`、`written bytes=10150 bom=False`（第二次 `mvnLinesPatched=3 totalLines=272`）。

## DB-08 隔离性

`docker ps --filter "name=docker-"` → 15 个 Dify 容器完好。

## DB-09 bat JDK 探测

```
mini bat exit=0
    [提示] 未找到 D:\jdk-11，使用当前 JAVA_HOME 并跳过 enforcer 检查
  RESULT FLAG=[-Denforcer.skip]
leftover mini bat: False
FULL_BACKEND_MVN_EXITCODE=0      # mvn -q compile -DskipTests -Denforcer.skip（JDK 17，三个模块）
error lines=0
```

未跳过 enforcer 时：`The JAVA_HOME environment variable is not defined correctly`（`D:\jdk-11` 不存在，`D_drive_exists=False`）。

## ENG-01 / ENG-02 真实浏览器端到端

引擎 `node dist/index.js`（`PORT=3001`），Chrome 按命令行含 `playwright` + `--remote-debugging-pipe` 识别：

```
hang server listening on 3999: True
engine listening=True pid=25980
baseline engine chrome procs = 0
A submit: {"executionId":"16d805c2-...","status":"queued"}
A result: status=failed error=page.goto: Protocol error (Page.navigate): Cannot navigate to invalid url
A after: engine chrome procs = 0  leak=False
B submit: {"executionId":"f8f9a0bd-...","status":"queued"}
B during (+4s): engine chrome procs = 4  (before=0)
B result: status=failed error=page.goto: net::ERR_ABORTED; maybe frame was detached?
B after: engine chrome procs = 0  leak=False
VERDICT: A_noLeak=True B_noLeak=True finalEngineChrome=0 (baseline=0)
```

引擎日志（`execute-service/logs/execute-service-2026-11-30.log`）：

- 入队 `time:1796034806030`（leak-b "Worker started"）
- `time:1796034804038` → `{"level":40,"executionId":"f8f9a0bd-...","timeoutMs":8000,"msg":"执行超时，正在关闭浏览器并取消任务"}`（正好 +8s）

## ENG-03 / ENG-04 / ENG-05 启动清理与日志

```
seeded residue + an expired log file
startup-cleanup: cache=False dump=False downloads=False tmp=False reportKept=True
log-prune: expired2000log exists=False
```

日志行 2：`{"removed":4,"paths":["...midscene_run\\cache","...\\dump","...\\downloads","...\\_tmp_e2e_residue"],"msg":"已清理上次运行的残留目录"}`。
落盘核对：`execute-service-2026-11-30.log  14221B`；单独加载 `dist/utils/logger.js` 写一行 → stdout 1 行 + 文件 100B。

修复过程中的实测（pino）：
- `pino({ streams: [...] })`：pino 核心不处理 `streams` 选项 → 两个目标均收到 0 条。
- `pino({ stream: multistream })`：`opts.stream` 同样被忽略（`normalizeArgs` 只读第二参数）。
- `pino(opts, multistream)`：stdout 与按天文件同时写入。原代码两个分支的文件日志配置均未生效。

## ENG-06 / ENG-07 单测与类型检查

```
tsc --noEmit            exit=0
vitest run              exit=0   Test Files 4 passed | Tests 18 passed
  tests/yaml-runner.test.ts        6
  tests/runtime-cleanup.test.ts    4   （red 阶段：Cannot find module '../src/utils/runtime-cleanup.js'）
  tests/browser-registry.test.ts   4   （red 阶段：Cannot find module '../src/core/browser-registry.js'）
  tests/logger.test.ts             4
build (tsc)             exit=0
```

## LOG-03 后端编译

```
$ mvn -q -pl platform-service -am compile -DskipTests -Denforcer.skip   (JAVA_HOME=JDK 17)
MVN_EXITCODE=0
```

## START 启动超时与运行中无法登录（2026-12-09）

修复后完整运行 `start-platform.bat`（JDK 11）：约 42 秒全部就绪，三条登录链路（8081 / 8080 / 3000）均返回 200。

修复过程中复现到一次「平台起不来」：给文件日志用普通编码器时，日志格式里的 `%tid` 报 Logback 配置错误；改用 `TraceIdPatternLogbackLayout` 后恢复。

2026-12-09 14:46 复核（服务由 `start-platform.bat` 启动，运行中）：

```
port 3000 listening=1
port 3001 listening=1
port 8080 listening=2
port 8081 listening=1
port 8761 listening=2
8081 health=200 {"status":"UP"}
3001 health=200 {"status":"ok","uptime":1418.7}
backend/platform-service/logs/platform-service.log  size=1606865  lastWrite=2026-12-09 14:46:19
```

日志末行示例（文件输出带 `[TID: N/A]` 字段）：

```
2026-12-09 14:46:19.772 WARN  [org.springframework.kafka.KafkaListenerEndpointContainer#0-0-C-1] [TID: N/A] platform-service o.apache.kafka.clients.NetworkClient - [Consumer clientId=consumer-platform...
```

bat 改动按 GBK 写回、无 BOM（`size=10976 bom=False`）。

未复测：长时间空闲后的数据库连接（START-06）、超时分支的日志打印（START-03）。
