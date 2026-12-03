# login-method-toggle Specification

## Purpose
TBD - created by archiving change login-toggle-and-case-url. Update Purpose after archive.

## Requirements

### Requirement: 登录方式启停

登录方式 SHALL 支持启用与禁用，默认启用。禁用只影响执行期的统一登录注入，不解除用例与该登录方式的绑定。

#### Scenario: 启用状态下执行
- **WHEN** 用例绑定的登录方式为启用且类型不是 none
- **THEN** 平台下发登录负载，执行机先执行登录阶段再执行业务步骤

#### Scenario: 禁用状态下执行
- **WHEN** 用例绑定的登录方式被禁用
- **THEN** 平台不下发登录负载，执行机不执行统一登录阶段
- **AND** 用例描述中的登录步骤不被剥离，由脚本自行完成登录

#### Scenario: 重新启用
- **WHEN** 用户把已禁用的登录方式重新启用
- **THEN** 后续执行恢复统一登录流程，无需重新绑定用例

### Requirement: 更新登录方式不强制 projectId

更新登录方式 SHALL 允许请求体不含 `projectId`，此时沿用库中原值；创建时 `projectId` 仍为必填。

#### Scenario: 详情页保存并应用
- **WHEN** 用户在用例详情页修改登录信息后点击“保存并应用”
- **THEN** 更新成功，不再返回 `projectId is required`

#### Scenario: 创建缺少 projectId
- **WHEN** 创建登录方式时未提供 `projectId`
- **THEN** 返回 400 且错误信息说明缺少项目
