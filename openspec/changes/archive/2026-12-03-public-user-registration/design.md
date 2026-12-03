# Design: 登录页自助创建用户

## 后端

### 端点在 AuthController（免鉴权）

```
GET  /api/platform/auth/register/projects?name=&size=20
     → projectService.searchActive(name, size)  // deleted=0 + name like + updatedAt desc + 分页截断
     → [{id, name, description}]                // ProjectOptionResponse，最小字段集

POST /api/platform/auth/register
     body: {username, password, confirmPassword, projectIds[]}
     → registrationService.register(body)
     → 201 {userInfo..., projectIds}
     → 400 {"error":"两次输入的密码不一致" | "所属项目不存在或已删除，请重新选择" | "用户名不能为空"}
     → 409 {"error":"用户名已存在"}
```

- 控制器只做异常到 HTTP 状态码的映射（`IllegalStateException→409`、`IllegalArgumentException→400`），业务编排在 service。
- 类上加 `@Validated`，`size` 用 `@Min(1) @Max(50)` 约束（防大结果集）。

### RegistrationService.register（事务编排）

```
1. passwordsMatch(password, confirmPassword)   // null 视为不一致
2. normalizeUsername → trim
3. userService.getByUsername != null → IllegalStateException("用户名已存在")
4. normalizeProjectIds：去 null/空白/去重，保持提交顺序；空 → 400
5. projectService.listActiveByIds(ids) 校验全部有效
   （matchedIds.size() != projectIds.size() → 400，避免"部分项目静默丢失"）
6. 组装 User：role=general（固定）、status=1、displayName=username
7. userService.registerUser(user, rawPassword, ids)  // 同一 @Transactional：createUser(BCrypt) + assignProjects
```

- 选择 service 而非控制器内联：控制器保持"校验+响应"，编排可被单测覆盖（Mock UserService/ProjectService）。
- `ProjectService` 新增两个查询方法，方便 Mock（`lambdaQuery()` 在 Mock 下不可用）。

### 免鉴权白名单

```java
.antMatchers("/api/platform/auth/register").permitAll()
.antMatchers("/api/platform/auth/register/**").permitAll()
```

### 单测（RegistrationServiceTest，Mockito，DB 全 Mock）

密码不一致不触库、用户名重复 409 语义且不创建、项目全空白被拦、含无效项目 ID 被拦、
成功路径断言 role/status/displayName 与项目 ID 去重顺序、`normalizeProjectIds` 与 `passwordsMatch` 边界。

## 前端

### api 层

- `api/auth.ts`：`searchRegisterProjects(name?, size=20)`、`registerUser({username,password,confirmPassword,projectIds})`；导出 `RegisterProjectOption`。
- `api/axios.ts`：400/409 且响应含 `error` 时优先展示后端文案（原来只处理 400，409 会显示 "Request failed with status code 409"）。

### 登录页（views/login/index.vue）

- 登录按钮下方 `login-footer`：`还没有账号？创建用户`。
- `el-dialog`（append-to-body / destroy-on-close）表单：
  - 用户名：required + 3-50 + `^[A-Za-z0-9_.-]+$`（与后端 `UserCreateRequest` 规则一致）；
  - 密码：required + 6-128；
  - 确认密码：自定义 validator 与密码比对；
  - 所属项目：`el-select multiple filterable remote` + `remote-method`，必选至少 1 项。
- 远程搜索：300ms 防抖 + 自增序号丢弃过期响应；空关键字时拉取最近更新的 20 个项目。
- 已选项回显：`knownProjects` 缓存 + `projectDisplayOptions` 计算属性把"已选但不在当前搜索结果"的项补回下拉，避免多选标签退化成裸 ID。
- 成功：提示"创建成功，请使用新账号登录"、关闭弹窗、回填登录用户名；失败：toast 由 axios 拦截器统一弹出（页面 catch 只记录日志，避免双 toast）。

## 文件清单

| 层 | 文件 | 改动 |
|---|---|---|
| 后端 | `model/RegisterRequest.java` | 新增（username/password/confirmPassword/projectIds 校验） |
| 后端 | `model/ProjectOptionResponse.java` | 新增（最小字段项目选项） |
| 后端 | `service/RegistrationService.java` | 新增（注册编排 + 静态归一化工具） |
| 后端 | `service/UserService.java` | +`registerUser`（创建+分配项目同事务） |
| 后端 | `service/ProjectService.java` | +`searchActive` / `listActiveByIds` |
| 后端 | `controller/AuthController.java` | +2 个免鉴权端点，`@Validated` |
| 后端 | `security/SecurityConfig.java` | 白名单 +register |
| 后端 | `test/.../RegistrationServiceTest.java` | 新增（7 用例） |
| 前端 | `api/auth.ts` | +注册与项目搜索封装 |
| 前端 | `api/axios.ts` | 409 展示后端 error 文案 |
| 前端 | `views/login/index.vue` | 创建用户入口 + 弹窗 + 远程搜索多选 |
