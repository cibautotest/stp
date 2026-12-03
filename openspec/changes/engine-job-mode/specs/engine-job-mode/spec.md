## Purpose

让执行引擎能以"一次性作业"的形态在容器内运行：读取一份作业文件，串行执行其中的用例，合并报告后退出。这是平台纳管执行节点的运行基础，HTTP 模式保持不变。

## ADDED Requirements

### Requirement: 按作业文件启动

引擎 SHALL 提供作业入口：从 `STP_JOB_DIR`（默认 `/stp/job`）读取 `job.json`，校验 `jobId`、`items`、`merge` 的结构与每条 `items[]` 的执行请求字段。校验失败时 SHALL 以退出码 2 结束，且不执行任何用例。

#### Scenario: 作业文件合法
- **WHEN** `job.json` 通过校验
- **THEN** 引擎开始按顺序执行 `items`

#### Scenario: 作业文件缺失或非法
- **WHEN** `job.json` 不存在，或缺少 `jobId`，或 `items` 为空，或某条用例字段不合法
- **THEN** 引擎输出错误原因并以退出码 2 退出，没有任何用例被执行

### Requirement: 作业内用例严格串行

引擎 SHALL 按 `items` 顺序逐条执行，前一条到达终态后才开始下一条；某条用例失败 SHALL NOT 中断后续用例。

#### Scenario: 中间一条失败
- **WHEN** 三条用例中第二条失败
- **THEN** 第三条仍然被执行

#### Scenario: 顺序
- **WHEN** 作业包含多条用例
- **THEN** 任意时刻最多只有一个浏览器在执行作业内的用例

### Requirement: 每条用例的行为与 HTTP 模式一致

作业内每条用例 SHALL 复用现有 Worker 逻辑：执行 ID 取自作业文件，报告上传、用例缓存与登录缓存回传、录制脚本回传、结果回调平台的行为与 `/execute/async` 相同。

#### Scenario: 用例执行完成
- **WHEN** 作业内某条用例执行完成
- **THEN** 平台收到该用例的结果回调，报告已按其执行 ID 上传，回调中的 `executionId` 等于作业文件中的值

### Requirement: 每条用例开始前清理下载目录

引擎 SHALL 在每条用例开始前清空 `midscene_run/downloads`，防止前一条用例下载的文件干扰后一条的文件断言。

#### Scenario: 前一条有下载
- **WHEN** 第一条用例下载了文件，第二条用例开始
- **THEN** 第二条用例开始时 `midscene_run/downloads` 为空

### Requirement: 作业结束时合并报告

作业带 `merge` 且所有用例到达终态时，引擎 SHALL 把各用例报告合并为一份，并以 `merge.reportId` 作为报告 ID 上传到平台。合并失败 SHALL NOT 改变各用例已上报的结果。

#### Scenario: 合并成功
- **WHEN** 作业带 `merge` 且所有用例到达终态
- **THEN** 平台收到 ID 为 `merge.reportId` 的合并报告

#### Scenario: 合并失败
- **WHEN** 合并过程抛出异常
- **THEN** 各用例的回调与单份报告保持不变，引擎以退出码 2 退出

#### Scenario: 未配置合并
- **WHEN** 作业不带 `merge`
- **THEN** 引擎不执行合并

### Requirement: 退出码反映作业结果

引擎 SHALL 按下面的约定以退出码反映作业结果：

- 退出码 `0`：所有用例到达终态（用例失败不影响）；
- 退出码 `2`：作业文件无效、合并失败或未捕获异常；
- 退出码 `1`：进程异常退出。
用例失败 SHALL NOT 改变退出码。

#### Scenario: 全部成功
- **WHEN** 所有用例成功且合并成功
- **THEN** 退出码为 0

#### Scenario: 有用例失败
- **WHEN** 存在失败的用例，但作业流程完整走完
- **THEN** 退出码为 0，失败由各用例的回调体现

### Requirement: 作业模式不启动 HTTP 服务与队列

作业模式下引擎 SHALL NOT 监听端口，SHALL NOT 使用内存队列与 Worker 池。

#### Scenario: 启动作业
- **WHEN** 以作业入口启动
- **THEN** 没有端口被监听，用例不经过队列直接执行

### Requirement: HTTP 模式行为不变

现有 HTTP 入口（`/execute/async`、`/execute/sync`、状态、取消、合并报告等）SHALL 保持原有行为。

#### Scenario: 自建执行机
- **WHEN** 以原有入口启动引擎
- **THEN** 行为与本变更之前一致
