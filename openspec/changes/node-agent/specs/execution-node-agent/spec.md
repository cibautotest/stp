## Purpose

在执行节点上以轻量常驻组件维持与平台的联系，并按平台下发的作业拉起、监视、清理引擎容器。节点只主动连平台，不暴露任何端口。

## ADDED Requirements

### Requirement: 定时心跳

agent SHALL 按固定间隔（默认 10 秒，可配置）向平台上报节点名称、并发容量、标签、运行中的作业 ID、本地已有的引擎镜像及版本信息。心跳失败 SHALL NOT 影响正在运行的容器。

#### Scenario: 正常心跳
- **WHEN** agent 运行中
- **THEN** 平台每隔一个心跳间隔收到一次该节点的状态

#### Scenario: 平台暂时不可达
- **WHEN** 心跳请求失败
- **THEN** agent 记录日志并在下一周期重试，运行中的作业容器不受影响

### Requirement: 领取作业并启动容器

agent SHALL 仅在有空余并发位时长轮询平台。领到作业后 SHALL 把作业文件写入作业目录（仅 agent 可写，引擎容器内的用户可读），以作业指定的镜像启动容器，并上报 `STARTED` 事件。容器 SHALL 带标签 `stp.job.id=<jobId>`，受内存、CPU、进程数限制，丢弃全部能力并禁止提权，只读挂载作业目录，不挂载其他宿主机目录。

#### Scenario: 启动成功
- **WHEN** agent 领到作业且镜像在本地
- **THEN** 容器启动，带指定标签与限制，平台收到 `STARTED` 事件

#### Scenario: 无空余并发位
- **WHEN** 运行中的作业数等于并发容量
- **THEN** agent 不向平台长轮询

#### Scenario: 作业 ID 非法
- **WHEN** 下发的作业 ID 含有路径分隔符等非法字符
- **THEN** agent 拒绝该作业并上报 `START_FAILED`

### Requirement: 监视容器并上报结束

agent SHALL 周期性检查运行中容器的状态。容器退出时 SHALL 采集退出码与日志尾部，上报 `EXITED` 事件，然后删除容器与作业目录。

#### Scenario: 正常结束
- **WHEN** 容器以退出码 0 结束
- **THEN** 平台收到 `EXITED` 事件（含退出码 0、开始与结束时间、日志尾部），容器与作业目录被清理

### Requirement: 启动失败上报

镜像拉取失败、Docker 报错等导致容器未能启动时，agent SHALL 上报 `START_FAILED` 事件并附错误信息，该作业 SHALL NOT 占用并发位。

#### Scenario: 镜像不存在
- **WHEN** 作业指定的镜像拉取失败
- **THEN** 平台收到 `START_FAILED` 事件及错误信息

### Requirement: 按平台指令取消作业

心跳响应中出现的待取消作业，agent SHALL 停止对应容器，并上报带 `cancelled` 标记的 `EXITED` 事件。

#### Scenario: 取消运行中的作业
- **WHEN** 心跳响应的 `cancelJobIds` 含某运行中的作业
- **THEN** agent 停止该容器并上报 `EXITED`（`cancelled = true`）

### Requirement: 作业超时终止

容器运行时长超过作业给定的 `maxRuntimeSec` 时，agent SHALL 停止容器并上报带 `timedOut` 标记的 `EXITED` 事件。

#### Scenario: 超时
- **WHEN** 容器运行时长超过 `maxRuntimeSec`
- **THEN** 容器被停止，`EXITED` 事件的 `timedOut = true`

### Requirement: 重启后重新认领作业容器

agent 启动时 SHALL 按标签 `stp.job.id` 查找运行中的容器并纳入监视与心跳上报；平台不再追踪的作业（出现在 `cancelJobIds` 中）SHALL 被停止并清理。

#### Scenario: agent 重启
- **WHEN** agent 重启时有两个作业容器在运行
- **THEN** 这两个作业继续被监视，并出现在心跳的运行中作业列表里

#### Scenario: 孤儿作业
- **WHEN** 平台心跳响应把某运行中的作业列入 `cancelJobIds`
- **THEN** agent 停止并清理该容器

### Requirement: 自动拉取目标镜像

心跳响应带目标镜像且本地不存在时，agent SHALL 拉取该镜像；拉取同一时间只进行一个。拉取完成前 agent SHALL NOT 领取需要该镜像的作业。

#### Scenario: 发布新版本
- **WHEN** 心跳响应给出本地没有的目标镜像
- **THEN** agent 拉取该镜像，拉取完成后的心跳把它列入本地镜像

### Requirement: 一次性运行模式

agent SHALL 支持 `run-job` 模式：按给定的作业文件与镜像启动一个引擎容器，等待其结束并打印退出码后退出，事件同样上报平台。

#### Scenario: 手动联调
- **WHEN** 执行 `node-agent run-job --job-file <路径> --image <镜像>`
- **THEN** 容器运行至结束，终端打印退出码与日志尾部
