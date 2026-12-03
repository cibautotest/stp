# Proposal: 登录页自助创建用户

## 背景 (Why)

平台用户此前只能由管理员在「用户管理」页创建（`POST /api/platform/users`，`@PreAuthorize("hasRole('SYSADMIN')")`），并需管理员二次进入「分配项目权限」弹窗逐个勾选项目。新同学首次接入时必须等管理员操作，链路长。需要让新用户在登录页自助注册，并直接选择所属项目。

## 目标 (What)

1. 登录页新增「创建用户」入口（登录按钮下方），弹窗表单包含：用户名、密码、再次确认密码、所属项目（**多选**）。
2. 所属项目选择器支持**按项目名称模糊搜索**（远程搜索，输入即查）。
3. 后端新增两个免鉴权接口（匿名可用，注册入口在登录前）：
   - `POST /api/platform/auth/register`：创建 `general` 用户并分配所选项目；
   - `GET /api/platform/auth/register/projects?name=&size=`：按名称模糊搜索未删除项目，仅返回 `id/name/description`。
4. 注册成功后自动回填登录用户名，提示使用新账号登录。

## 关键决策与约束

- **免鉴权边界**：注册与项目搜索必须免鉴权，白名单在 `SecurityConfig` 显式声明（`/api/platform/auth/register`、`/api/platform/auth/register/**`）。
- **项目信息最小暴露**：匿名可访问的项目搜索接口只返回 `id/name/description`，不返回 `executeServiceUrl`、SkyWalking、Kafka 等配置（`ProjectOptionResponse` 专用于此）。
- **新用户默认权限最小化**：角色固定 `general`（不接受前端传 role）、状态默认启用、项目权限严格等于所选项目（全量分配，不做增量）。
- **密码一致性在服务层校验**（Bean Validation 无法跨字段）；用户名重复返回 409、项目无效/密码不一致返回 400，中文文案由 axios 拦截器统一展示。
- **事务一致性**：用户落库 + 项目权限落库在同一事务（`UserService.registerUser`）。
- **字段四层同步不涉及**：本特性不涉及执行引擎请求字段。

## 范围 (Scope)

- In：
  - 后端 `model/RegisterRequest.java`、`model/ProjectOptionResponse.java`；
  - 后端 `service/RegistrationService.java`（校验编排）、`service/UserService#registerUser`、`service/ProjectService#searchActive/listActiveByIds`；
  - 后端 `controller/AuthController`（两个免鉴权端点）、`security/SecurityConfig`（白名单）；
  - 前端 `api/auth.ts`（`registerUser` / `searchRegisterProjects`）、`api/axios.ts`（409 展示后端文案）、`views/login/index.vue`（入口 + 弹窗 + 远程搜索多选）；
  - 单测 `RegistrationServiceTest`。
- Out：
  - 注册审批/邮件验证/验证码校验（登录页验证码当前未启用）；
  - 用户管理页的创建流程改造（保持原样）；
  - `AuthService.login` 密码校验被注释的历史遗留问题（本次不动，但注册功能上线后建议尽快恢复）。

## 影响

- 新增 2 个免鉴权端点；无 SQL 迁移（复用 `users`、`user_projects`）。
- 匿名用户可枚举项目名称（产品要求如此定，若后续收紧需改为邀请码/审批）。
- 前端登录页新增 1 个按钮 + 1 个弹窗组件，原有登录逻辑未改。
