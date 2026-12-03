# plugin-login-feedback Specification

## Purpose
TBD - created by archiving change plugin-login-feedback-fix. Update Purpose after archive.

## Requirements

### Requirement: 登录失败提示必须反映真实原因

系统 SHALL 区分「账号密码错误」与「平台地址/服务异常」，不得把所有失败都提示为密码错误。

#### Scenario: 账号密码确实错误

- **WHEN** 平台返回 HTTP 401
- **THEN** 提示「账号或密码错误。请确认该账号已在 {当前平台地址} 注册」

#### Scenario: 平台地址指向非 STP 服务

- **WHEN** 平台地址返回 HTML 错误页或非 2xx 且无 JSON 错误体
- **THEN** 提示「平台响应异常（HTTP {状态码}），请确认平台地址 {地址} 是否正确」

#### Scenario: 平台不可达或超时

- **WHEN** fetch 抛网络异常或超过 12 秒未响应
- **THEN** 提示「网络错误：无法连接/连接超时…{当前平台地址}」，并自动弹出平台地址配置弹窗

### Requirement: 登录按钮点击必须有即时反馈

系统 SHALL 保证点击登录后用户能看到明确状态变化，且任何情况下按钮不会卡死在禁用态。

#### Scenario: 未填写平台地址时点击登录

- **WHEN** 平台地址为空且用户点击「登录」
- **THEN** 按钮可点击，显示「请先填写平台服务地址（如 http://10.3.71.237:8081），再点登录」并聚焦地址框

#### Scenario: 登录请求进行中

- **WHEN** 登录请求已发出
- **THEN** 按钮文案变为「登录中...」并禁用，重复点击不产生第二次请求

#### Scenario: 登录流程异常

- **WHEN** 认证模块缺失或登录过程抛异常
- **THEN** 展示具体异常提示，按钮恢复为「登录」且可点击

### Requirement: 清除按钮只清除历史录制步骤

系统 SHALL 在清除操作中仅删除录制步骤相关数据，保留登录信息、平台地址与项目选择。

#### Scenario: 用户点击「清空」

- **WHEN** 用户确认清除
- **THEN** 清空所有项目的步骤日志与「已生成用例」标记
- **AND** `midscene_auth_token`、`midscene_auth_username`、`midscene_platform_url`、`midscene_project_list`、`midscene_project_id` 保持不变（无需重新登录、无需重填地址）
