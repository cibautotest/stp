## Purpose

平台以节点凭证识别执行节点，并记录节点的在线状态、容量、镜像与运行中的作业，为后续的作业派发提供依据。

## ADDED Requirements

### Requirement: 管理员创建节点并获得凭证

sysadmin SHALL 能创建执行节点（名称、并发容量、标签），创建响应 SHALL 返回节点凭证且仅此一次；节点列表 SHALL NOT 返回凭证。

#### Scenario: 创建节点
- **WHEN** sysadmin 创建名为 `node-a`、并发容量为 3 的节点
- **THEN** 返回节点 ID 与节点凭证，列表中出现该节点（状态为离线）

#### Scenario: 普通用户创建
- **WHEN** 非 sysadmin 用户调用创建接口
- **THEN** 请求被拒绝

### Requirement: 心跳登记节点状态

平台 SHALL 按 `X-Node-Token` 识别节点，收到心跳时更新其最近心跳时间、状态（在线）、容量、标签、本地镜像与运行中的作业。

#### Scenario: 首次心跳
- **WHEN** 携带有效节点凭证的心跳到达
- **THEN** 节点状态变为在线，容量、镜像、运行中作业被记录

#### Scenario: 凭证无效
- **WHEN** 心跳未带凭证或凭证不匹配任何节点
- **THEN** 返回 401

### Requirement: 节点内部接口鉴权

心跳、长轮询、作业事件上报三类内部接口 SHALL 免登录但校验节点凭证；被禁用的节点 SHALL NOT 领到新作业，但其心跳与事件上报仍被接受。

#### Scenario: 禁用节点长轮询
- **WHEN** 状态为已禁用的节点长轮询
- **THEN** 返回"无作业"

### Requirement: 心跳超时标记离线

节点超过配置的时长（默认 60 秒）没有心跳时，平台 SHALL 把它标记为离线。

#### Scenario: agent 停止
- **WHEN** 节点停止心跳超过 60 秒
- **THEN** 节点列表中该节点显示为离线

### Requirement: 长轮询在无作业时保持连接

长轮询接口在没有可派发作业时 SHALL 保持请求至多 25 秒，然后返回"无作业"（HTTP 204）。本变更中平台尚不产生作业，恒返回无作业。

#### Scenario: 空轮询
- **WHEN** 在线节点发起长轮询
- **THEN** 至多 25 秒后收到 HTTP 204

### Requirement: 接受作业事件上报

平台 SHALL 接受 `STARTED`、`EXITED`、`START_FAILED` 三类作业事件并返回成功；本变更只记录事件，账本处理由后续变更实现。

#### Scenario: 上报事件
- **WHEN** 节点上报某作业的 `EXITED` 事件
- **THEN** 返回成功，事件内容可在平台日志中查到
