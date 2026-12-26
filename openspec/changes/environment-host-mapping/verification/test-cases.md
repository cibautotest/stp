# Test Cases: environment-host-mapping

## 单元测试（代码位置）

### 后端 `backend/platform-service`

文件：`src/test/java/com/smarttesting/platform/service/EnvironmentServiceTest.java`

| 用例 | 覆盖点 | 预期 |
|---|---|---|
| `normalizeHostMappingValidation` | null / 空串 / `{}` → null；域名去空白转小写；非对象 / 非法 JSON / 非字符串值 / 非法 IPv4 / 回环 / `localhost` / `*.localhost` / `host.docker.internal` / 非法域名 / 大小写重复 / 严格重复键 / 超过 100 条 | 合法值规范化，非法值抛 `IllegalArgumentException` 并含对应提示 |
| `hostMappingPersistAndClear` | 创建时规范化入库；`hostMappingOf` 容错过滤非法条目与非法 JSON；更新传空串清除（显式置空）；更新非法映射被拒 | 规范化值落库；读取仅返回合法条目；清除后返回 null 且走显式 update |

文件：`src/test/java/com/smarttesting/platform/service/JobQueueServiceTest.java`

| 用例 | 覆盖点 | 预期 |
|---|---|---|
| `payloadMergesHostMappingFirstWins` | 多作业项 `hostMapping` 按 seq 合并；同名域名不同 IP 先入队者优先；无映射项不影响 | `extraHosts` 为并集且冲突取第一项 |
| `claimBuildsPayload`（补充断言） | 无域名映射 | `extraHosts` 为 null（不序列化） |

文件：`src/test/java/com/smarttesting/platform/service/CaseExecutionParameterTest.java`

| 用例 | 覆盖点 | 预期 |
|---|---|---|
| `hostMappingSnapshotWithoutPlaceholders` | 用例不含 `${}` 占位符但绑定了带域名映射的环境 | `buildExecuteRequest` 仍快照出 `hostMapping` |
| `hostMappingAbsentWhenEnvironmentHasNone` | 环境未配置映射 | `hostMapping` 为 null |

文件：`src/test/java/com/smarttesting/platform/controller/InternalNodeControllerTest.java`

| 用例 | 覆盖点 | 预期 |
|---|---|---|
| 既有用例 | `NodeJobPayload` 兼容构造 | 编译并通过 |

### node-agent

文件：`src/test/java/com/smarttesting/agent/DockerCliTest.java`

| 用例 | 覆盖点 | 预期 |
|---|---|---|
| `buildRunArgsWithExtraHosts` | 合法 `域名:IP` 生成 `--add-host`（域名转小写、仅一条）；额外冒号 / `localhost` / `host.docker.internal` / `127.x` / 非法域名 / 越界 IP 丢弃；`host.docker.internal:host-gateway` 保留；null 安全 | 仅合法条目进入 docker 参数 |
| 既有 `buildRunArgs*` 用例 | 新增参数后参数结构不变 | 通过 |

文件：`src/test/java/com/smarttesting/agent/PlatformClientTest.java`

| 用例 | 覆盖点 | 预期 |
|---|---|---|
| `poll`（扩展） | 解析 `extraHosts` 数组；老平台缺失该字段按空列表 | 顺序与内容一致；缺失不报错 |

文件：`src/test/java/com/smarttesting/agent/NodeAgentTest.java`

| 用例 | 覆盖点 | 预期 |
|---|---|---|
| `passesExtraHostsToDockerRun` | 平台载荷含合法 + 非法条目 | docker 参数只包含合法 `--add-host` |

### 执行引擎（仅契约测试，无运行时改动）

文件：`execute-service/test/job-schema.test.ts`

| 用例 | 覆盖点 | 预期 |
|---|---|---|
| 平台附加的 hostMapping / extraHosts 字段被忽略而不是拒绝 | 平台下发 jobFile 含附加字段时 `parseJobFile` 仍通过并剥离 | 通过 |

## 前端

- 改动文件：`frontend/src/components/env/EnvironmentEditor.vue`、`frontend/src/types/index.ts`
- 验证方式：ReadLints 零错误（按项目约定视图组件不写单测）
