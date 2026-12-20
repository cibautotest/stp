# 验证证据：node-agent

> 记录时间：2026-12-14。环境：Windows 本机，Docker Desktop（Docker 29.7.2），JDK 11，Maven 3.9；平台 `localhost:8081`（由 jar 启动，数据库 `uitest`）。本文件不记录节点凭证的值。

## 1. 编译与单元测试

| 检查项 | 命令 | 结果 |
|---|---|---|
| 平台后端编译 | `cd backend; mvn -q -pl platform-service -am compile -DskipTests` | 退出码 0 |
| 平台后端单测 | `mvn test`（`ExecutionNodeServiceTest`、`InternalNodeControllerTest`） | 14 条全部通过，退出码 0 |
| agent 编译打包 | `cd node-agent; mvn -q package` | 退出码 0，产出 `target/node-agent.jar`（约 2.7MB） |
| agent 单测 | `mvn test`（`DockerCliTest`、`JobStoreTest`、`NodeAgentTest`、`ImagesTest`、`PlatformClientTest`） | 23 条全部通过 |
| 迁移脚本 | `V20261214.1__add_execution_nodes.sql` | 平台启动时由 Flyway 自动执行成功，`execution_nodes` 表已建立 |

版本号说明：仓库中已有的最大迁移版本是 `20261213`，原计划的 `V20261128` 小于它，会被 Flyway 当成已执行而不运行，因此改为 `V20261214.1`。

启动平台时遇到一个与本次改动无关的阻塞：已有的 `V20261213__add_case_variables.sql` 第一行注释中含有 `${case.路径}`，Flyway 把它当成占位符解析而报错，迁移无法执行。本次只把该注释改成不含 `${}` 的写法（`引用写法 以 case. 开头的路径`），表结构内容没有改动。

## 2. 平台接口实测

使用 sysadmin 账号调用，节点通过 `POST /api/platform/nodes` 创建。

| 检查项 | 请求 | 结果 |
|---|---|---|
| 创建节点（A1） | `POST /api/platform/nodes`（sysadmin） | 201，响应包含凭证；列表中出现该节点，状态为离线 |
| 凭证只返回一次 | `GET /api/platform/nodes` | 响应中没有凭证字段 |
| 普通用户创建节点（A2） | 普通账号调用创建接口 | 403 |
| 心跳：无凭证 | `POST /api/platform/internal/nodes/heartbeat`，不带请求头 | 401 |
| 心跳：错误凭证 | 同上，`X-Node-Token` 为错误值 | 401 |
| 心跳：有效凭证 | 同上，正确凭证 | 200，节点状态变为在线 |
| 长轮询 | `POST /api/platform/internal/nodes/poll` | 约 26 秒后返回 204（本变更平台不下发作业） |
| 事件上报 | `POST /api/platform/internal/nodes/jobs/<作业ID>/events` | 200；作业 ID 不合法时返回 400 |
| 禁用节点（A5） | `POST /api/platform/nodes/{id}/disable` | 状态变为 `DISABLED`，此后心跳仍返回 200 |
| 启用节点 | `POST /api/platform/nodes/{id}/enable` | 状态恢复 |
| 停止 agent（A4） | 停止 agent 进程后观察列表 | 60 秒内状态变为离线 |

"节点被禁用时长轮询立即返回 204"是在上面实测之后补充的行为。补充后先用单测 `InternalNodeControllerTest` 验证；之后平台重新打包并重启，又做了一次接口实测：禁用节点后调用长轮询，17–53 毫秒内返回 204，同一时刻心跳仍返回 200；随后重新启用了该节点。

## 3. agent 接入实测

### 3.1 宿主机直接运行（A10）

在宿主机上运行 `java -jar node-agent/target/node-agent.jar`，环境变量为 `STP_PLATFORM_URL=http://localhost:8081`、`STP_NODE_TOKEN=<凭证>`、`STP_JOBS_DIR=C:\stp-jobs`、`STP_JOBS_HOST_DIR=C:\stp-jobs`。

| 检查项 | 结果 |
|---|---|
| 启动 | 日志"agent 启动"，其中含节点名、作业目录、并发数、Docker 版本（29.7.2） |
| 节点上线（A3） | 平台节点列表显示在线；容量信息为并发数 2、CPU 核数、内存；本地镜像为 `stp/execute:dev` |

### 3.2 容器方式运行（A9）

按 `node-agent/README.md` 第 2 节的 Windows 命令启动 agent 容器（挂载 Docker 套接字与 `C:\stp-jobs`，`STP_PLATFORM_URL=http://host.docker.internal:8081`，`STP_JOBS_HOST_DIR=C:\stp-jobs`）。

| 检查项 | 结果 |
|---|---|
| 镜像构建 | `stp/node-agent:dev` 构建成功，491MB。本机无法访问 Docker Hub，三个基础镜像通过镜像源 `docker.m.daocloud.io` 拉取 |
| 节点上线 | 平台显示该节点在线，信息与宿主机方式一致 |

### 3.3 运行一个作业（A8、A9、A13）

用 `run-job` 模式运行一个包含一条用例的作业，镜像为 `stp/execute:dev`。

| 检查项 | 结果 |
|---|---|
| 作业文件读取 | agent 把 `job.json` 写入作业目录，作业容器挂载后读取成功 |
| 用例执行 | 引擎容器以无头模式打开了被测页面并完成用例，报告上传到平台（平台报告 ID 284） |
| 结果回调 | 平台日志出现该用例的执行回调 |
| 退出码 | 0 |
| 容器参数（`docker inspect`） | 作业目录挂载为 `C:\stp-jobs\<作业ID>:/stp/job:ro,z`；共享内存 1GB；内存 2g；CPU 2；进程数上限 512；`CapDrop=[ALL]`；`NoNewPrivileges=true` |
| 清理 | 作业结束后容器与作业目录均已删除 |

### 3.4 重启认领与事件上报（A6、A7）

本变更中平台不会下发作业，所以用手工方式构造"agent 重启后发现有运行中的作业"的场景：先启动一个名称为 `stp-job-reclaimtest`、标签 `stp.job.id=reclaimtest` 的容器（镜像 `stp/execute:dev`，运行 40 秒后退出），再在宿主机启动 agent。

| 检查项 | 结果 |
|---|---|
| 认领 | agent 启动后日志为"重新认领运行中的作业: jobId=reclaimtest" |
| 心跳 | 运行期间平台收到的心跳请求体中 `runningJobIds` 为 `["reclaimtest"]` |
| 作业结束 | 容器退出后（agent 启动约 47 秒后）日志为"作业已结束: jobId=reclaimtest, exitCode=0, cancelled=false, timedOut=false" |
| 事件上报 | 平台日志显示 `POST /api/platform/internal/nodes/jobs/reclaimtest/events`，请求体 `"type":"EXITED"`，响应 200 |
| 清理 | 带标签的容器已不存在，作业目录为空 |

## 4. 验证过程中修复的问题

| 现象 | 原因 | 处理 |
|---|---|---|
| Windows 上 `docker ps` 的格式化输出引号丢失 | Go 模板里的引号被 Windows 命令行解析吃掉 | 格式改为 `{{.Names}}\|{{.State}}`，再从容器名解析作业 ID |
| 作业容器读不到 `job.json` | agent 以 0600 写入，引擎容器使用另一个用户 | 改为 0644；设计、规格与任务说明同步修改 |
| 请求平台地址时出现双斜杠 | 拼接地址时重复了分隔符 | 拼接时去掉多余的分隔符 |
| 缺少创建节点的响应类型 | 响应对象没有定义 | 新增 `NodeCreateResponse` |
| `run-job` 没有把作业文件写入作业目录 | 一次性模式漏掉了写入步骤 | 执行前先写作业文件 |

## 5. 尚未验证

| 项 | 说明 |
|---|---|
| A10 中"领作业、启动容器、上报事件与容器方式一致" | 平台在本变更中不下发作业；宿主机方式验证了上线、认领与事件上报，领作业由单测覆盖 |
| A11、A12 | 需要在内网的红帽 7 节点与制品库上验证，见 `node-agent/README.md` 第 4 节 |
| A7 中"作业运行中重启 agent"的真实派发场景 | 用手工构造的运行中容器代替，结论相同；平台派发作业后再复测一次 |
