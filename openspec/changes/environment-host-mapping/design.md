# Design: environment-host-mapping

## D1 配置模型：环境表独立字段

**选项**
- A. `environments` 新增 `host_mapping` 列（JSON 对象 `{"域名":"IPv4"}`）（**采用**）
- B. 复用 `environments.variables` 的保留键
- C. 项目级独立配置

**理由**：`variables` 是文本占位符 / 参数化 / AI 优化 / 导出共用的变量树，混入 hosts 映射会被当成普通变量列出、导出甚至被 AI 改写；项目级配置无法区分同项目不同环境的不同 IP。独立字段语义清晰、校验隔离。

格式与校验（`EnvironmentService.normalizeHostMapping`，保存时抛 `IllegalArgumentException` → 400）：
- JSON 对象，域名 → 字符串 IPv4；空串 / null / `{}` 存为 `null`
- 域名去空白、转小写，合法主机名（点分标签，每段 `[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?`）；统一小写后检测重复；严格重复键检测（`STRICT_DUPLICATE_DETECTION`）
- 仅 IPv4（含前导零 / 越界拒绝）；不允许多 IP / 通配符 / 端口
- 拒绝 `localhost`、`*.localhost`、`host.docker.internal`（agent 回调用 `host.docker.internal`）、`127.0.0.0/8`（容器内回环指向容器自身）
- 单环境上限 100 条
- 更新语义：`null` = 不改；空串 = 清除（`updateById` 忽略 null，显式 `UpdateWrapper.set("host_mapping", null)`）；读取侧 `hostMappingOf` 容错过滤非法条目，不阻断执行

## D2 生效范围：仅平台节点容器

- 本地执行机模型保持使用本机 `hosts`，不读取该配置（并发本地不可达回退平台节点时，因走平台派发链路会生效）。
- 容器内所有进程共享 `/etc/hosts`，NLP / YAML / CODE 三种模式、登录阶段与业务阶段均生效。
- 前端在"域名解析"页签明确提示生效范围。

## D3 快照时机：派发时

平台在组装执行请求时按"显式指定环境 > 用例绑定环境"（`resolveForCase`，不依赖 `${}` 占位符是否存在）解析实际环境，将 `hostMappingOf(env)` 写入 `ExecuteRequest.hostMapping`（仅非空时写入）。入口：
- `CaseExecutionService.buildExecuteRequest`（单用例 / 创建并执行 / 批量 / 测试计划 / 定时任务 / 预览共用）
- `DebugExecutionService`（调试按请求 `environmentId` 解析，环境非法时忽略并告警，不阻断调试）

写入后随请求序列化进 `execution_job_items.request_json`，排队期间修改环境不影响已入队作业。本地执行机 HTTP 请求体也会带该字段，引擎 zod 默认剥离未知字段，忽略之。

## D4 传递与注入：NodeJobPayload.extraHosts + docker --add-host

**选项**
- A. `NodeJobPayload.extraHosts`（`string[]`，元素 `域名:IP`）→ agent `--add-host`（**采用**）
- B. 复用 `env` 透传
- C. agent 写 hosts 文件挂载覆盖 `/etc/hosts`（与 Docker 托管 `/etc/hosts` 冲突，不采用）

**理由**：容器是 `USER node` + `--cap-drop ALL`，引擎自身无法写 `/etc/hosts`，必须由 agent 在 `docker run` 时注入；`--add-host` 是 Docker 原生机制，agent 已经在用（`host.docker.internal:host-gateway`）。

- 平台侧 `JobQueueService.buildPayload`：按 `seq` 升序遍历作业项，合并各 `hostMapping`；同域名同 IP 去重；同域名不同 IP **先入队者优先**，忽略后入队值并输出 warn 日志；无映射时不下发 `extraHosts` 字段（`@JsonInclude(NON_NULL)`）。
- agent 侧 `PlatformClient.poll` 解析数组（缺失按空列表，兼容老平台）；`DockerCli.sanitizeExtraHosts` 作防御性校验（同后端规则，非法条目丢弃并告警），合法条目逐条生成 `--add-host 域名:IP`。
- **不做版本门禁**：旧版 agent 忽略未知字段，部署时必须保证所有节点 agent 同步升级。
- `extraHosts` 仅传给 agent，不进入引擎运行逻辑（仍保留在 `job.json` items 中，引擎忽略）。

## D5 部署与验证

- 迁移脚本 `V20261224__add_environment_host_mapping.sql`（`ALTER TABLE environments ADD COLUMN host_mapping longtext ... AFTER variables`，UTF-8 无 BOM，版本号 > 20261208）。
- `platform-service` 重新打包 jar（启动时 Flyway 自动执行迁移）；前端重新构建 dist；`node-agent` 重新打包并逐节点升级。
- 验证按项目完成定义：后端 `mvn compile` + 单测、agent `mvn test`、前端改动文件零诊断错误；不做端到端实测。
