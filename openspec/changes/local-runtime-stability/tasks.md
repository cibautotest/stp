# 任务清单

## 1. 数据库容器化与幂等初始化

- [x] 1.1 新增 `docker/docker-compose.yml`（MySQL 8.0，项目名 `stp`，独立卷）
- [x] 1.2 新增 `docker/init-db.js`（stdin + --force 执行、忽略已存在类错误、结构校验）
- [x] 1.3 修复 `V20260827` 为幂等写法
- [x] 1.4 `start-platform.bat` 数据库段改为自动拉起容器 + 调用 `init-db.js`（保持 GBK）
- [x] 1.5 实测：容器运行中 / 容器已停止两种场景；从零库初始化；重复执行跳过
- [x] 1.6 `start-platform.bat` JDK 自动探测：无 `D:\jdk-11` 时回退 `JAVA_HOME` 并跳过 enforcer

## 2. 执行引擎资源治理

- [x] 2.1 `yaml-runner.ts` / `code-runner.ts` 浏览器启动段纳入 try/finally（`BrowserRegistry` 按执行登记）
- [x] 2.2 执行超时时关闭浏览器；进程退出时关闭在册浏览器（优雅退出）
- [x] 2.3 启动时清理 `midscene_run/{cache,dump,downloads}` 与 `_tmp_*` 残留
- [x] 2.4 日志按天滚动 + 保留天数限制（并修复 pino 输出流配置从未生效的问题）
- [x] 2.5 `npx tsc` 通过 + 单测（清理逻辑 / 登记表簿记 / 日志滚动与保留）
- [x] 2.6 真实浏览器端到端：启动段失败、执行超时两种场景 Chrome 进程不残留

## 3. 日志降噪

- [x] 3.1 `HttpRequestLoggingFilter` 请求/响应/Body 日志降为 DEBUG
- [x] 3.2 `ExecutionStatusSyncService`：核实后无需改动（原本仅在存在 RUNNING 记录时打印）
- [x] 3.3 后端 `mvn compile` 通过

## 4. 启动超时与运行中无法登录（2026-12-09）

- [x] 4.1 `start-platform.bat` 启动前清理占用 3000 / 执行引擎 / 8080 / 8081 / 8761 端口的残留进程
- [x] 4.2 platform-service 增加文件日志 `backend/platform-service/logs/platform-service.log`（按大小与时间滚动）
- [x] 4.3 bat 的 Platform 启动超时分支打印文件日志末 40 行，路径指向实际日志位置
- [x] 4.4 Druid 开启 `test-on-borrow`，避免拿到已被数据库端断开的空闲连接
- [x] 4.5 实测：完整运行 bat，各服务就绪；健康检查与文件日志落盘
