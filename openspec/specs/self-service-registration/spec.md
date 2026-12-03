# self-service-registration Specification

## Purpose
TBD - created by archiving change public-user-registration. Update Purpose after archive.

## Requirements

### Requirement: 登录页自助创建用户

系统 SHALL 允许未登录用户在登录页自助创建账号，并选择所属项目。

#### Scenario: 登录页展示注册入口
- **WHEN** 用户访问登录页 `/login`（未登录）
- **THEN** 登录按钮下方 SHALL 展示「创建用户」入口，点击后弹出注册表单

#### Scenario: 注册表单字段
- **WHEN** 注册弹窗打开
- **THEN** 表单 SHALL 包含用户名、密码、再次确认密码、所属项目四个必填项

#### Scenario: 前端校验
- **WHEN** 两次输入的密码不一致
- **THEN** 前端 SHALL 阻止提交并提示「两次输入的密码不一致」
- **AND** 用户名不满足 3-50 位 `[A-Za-z0-9_.-]` 时同样阻止提交
- **AND** 未选择任何所属项目时阻止提交

### Requirement: 所属项目按名称模糊搜索（多选）

注册表单的项目选择器 SHALL 支持多选，并支持按项目名称远程模糊搜索。

#### Scenario: 输入关键字搜索
- **WHEN** 用户在选择器中输入关键字
- **THEN** 系统 SHALL 调用 `GET /api/platform/auth/register/projects?name=<关键字>`（300ms 防抖）并展示匹配项目
- **AND** 已选中的项目在搜索结果变化后仍以名称回显

#### Scenario: 无匹配结果
- **WHEN** 关键字无匹配项目
- **THEN** 接口返回空数组，选择器展示无数据

### Requirement: 免鉴权注册接口

系统 SHALL 提供 `POST /api/platform/auth/register`（免鉴权）创建用户。

#### Scenario: 注册成功
- **WHEN** 提交合法用户名/密码/确认密码/项目列表
- **THEN** 系统 SHALL 创建角色为 `general`、状态为启用的用户（密码 BCrypt 加密）
- **AND** 按提交的项目列表全量分配项目权限（同一事务）
- **AND** 返回 201 与用户信息（不含密码）

#### Scenario: 密码不一致
- **WHEN** `password != confirmPassword`
- **THEN** 返回 400 `{"error":"两次输入的密码不一致"}`，不创建用户

#### Scenario: 用户名已存在
- **WHEN** 用户名已被未删除用户占用
- **THEN** 返回 409 `{"error":"用户名已存在"}`，不创建用户

#### Scenario: 所属项目无效
- **WHEN** 项目列表中存在不存在或已删除的项目 ID
- **THEN** 返回 400 `{"error":"所属项目不存在或已删除，请重新选择"}`，不创建用户

### Requirement: 免鉴权项目模糊搜索接口

系统 SHALL 提供 `GET /api/platform/auth/register/projects?name=&size=`（免鉴权）供注册页选择项目。

#### Scenario: 返回最小字段集
- **WHEN** 匿名调用该接口
- **THEN** 仅返回未删除项目的 `id/name/description`
- **AND** 不返回执行机地址、SkyWalking、Kafka 等配置字段
- **AND** `name` 为空时按更新时间倒序返回最近 `size` 个（`size` 上限 50）

### Requirement: 注册成功后的登录引导

注册成功后前端 SHALL 引导用户使用新账号登录。

#### Scenario: 注册成功后引导登录
- **WHEN** 注册接口返回成功
- **THEN** 前端 SHALL 提示「创建成功，请使用新账号登录」、关闭弹窗并把用户名回填到登录表单
