# 执行引擎镜像配置能力规格

## ADDED / MODIFIED Requirements

### Requirement: 管理员配置执行镜像

sysadmin SHALL 能在"执行节点"页输入一个完整镜像名并保存为当前执行镜像；镜像名不强制带标签，平台不再要求填写版本号或备注。

#### Scenario: 保存带标签的完整镜像名

- **WHEN** sysadmin 提交完整镜像名 `registry.example.com/stp/execute-service:1.0.0`
- **THEN** 平台保存该镜像为当前镜像，返回成功；历史记录保留该镜像

#### Scenario: 保存不带标签的完整镜像名

- **WHEN** sysadmin 提交 `registry.example.com/stp/execute-service`
- **THEN** 平台接受该镜像名并保存为当前镜像，不再报"必须带标签"

#### Scenario: 空或非法镜像名

- **WHEN** sysadmin 提交空字符串、包含空白或非法字符的镜像名
- **THEN** 平台返回明确错误，不保存

### Requirement: 平台不通知执行节点拉取镜像

平台 SHALL NOT 在下发心跳响应时携带待拉取镜像，也不 SHALL 要求节点本地镜像列表匹配作业镜像后才派发作业。

#### Scenario: 节点本地没有执行镜像

- **WHEN** 平台把使用 `img:1.0` 的作业派发给一个在线、有空位但本地没有该镜像的节点
- **THEN** 节点领取作业并执行 `docker run --pull=never ... img:1.0`，启动失败后上报 `START_FAILED`；平台把作业与关联执行记录、报告置为失败并带上错误信息

#### Scenario: 没有在线空闲节点

- **WHEN** 没有在线节点或节点都在占用中
- **THEN** 作业保持排队，状态接口返回"等待可用执行节点"

### Requirement: 节点本地镜像仅用于展示

agent SHALL 只是通过心跳上报本地镜像列表；SHALL NOT 自动拉取镜像。

#### Scenario: agent 启动作业

- **WHEN** 节点收到作业且本地没有该镜像
- **THEN** agent 不执行 `docker pull`，直接以 `--pull=never` 启动失败并上报错误
