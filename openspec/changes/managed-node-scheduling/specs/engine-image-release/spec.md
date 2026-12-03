## Purpose

引擎镜像版本由管理员在平台发布，节点自动拉取，作业只派给已具备所需版本的节点，保证执行端与平台的版本对齐。

## ADDED Requirements

### Requirement: 管理员发布引擎镜像版本

sysadmin SHALL 能发布引擎镜像（镜像地址、版本），发布后该版本成为当前版本；非 sysadmin SHALL NOT 能发布。

#### Scenario: 发布
- **WHEN** sysadmin 发布 `registry/stp/execute-engine:1.4.0`
- **THEN** 该版本成为当前版本，出现在版本历史中

#### Scenario: 普通用户发布
- **WHEN** 非 sysadmin 用户调用发布接口
- **THEN** 请求被拒绝

### Requirement: 作业入队时记录引擎版本

作业入队时 SHALL 记录当时的当前引擎版本，之后版本变化不影响已入队的作业。

#### Scenario: 发布新版本后
- **WHEN** 队列中有按旧版本入队的作业，此时发布了新版本
- **THEN** 这些作业仍按旧版本派发

### Requirement: 节点自动获知并拉取目标镜像

心跳响应 SHALL 携带当前版本的镜像；节点拉取完成后，其心跳上报的本地镜像 SHALL 包含该版本。

#### Scenario: 发布后节点更新
- **WHEN** 平台发布了新版本
- **THEN** 在线节点在后续心跳中获知该镜像并拉取，拉取完成后心跳里能看到它

### Requirement: 按版本派发

平台 SHALL 只把作业派给本地已具备该作业所需引擎版本的节点。

#### Scenario: 无节点具备版本
- **WHEN** 没有任何在线节点具备作业所需的引擎版本
- **THEN** 作业保持排队，状态查询的原因显示"等待具备该引擎版本的执行节点"

### Requirement: 版本历史可查看

sysadmin SHALL 能查看已发布的版本列表（镜像地址、版本、发布人、发布时间、是否当前）。

#### Scenario: 查看历史
- **WHEN** sysadmin 打开执行节点管理页
- **THEN** 能看到全部已发布版本及当前版本标记
