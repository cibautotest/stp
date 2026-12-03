# 验收用例清单：public-user-registration

单测代码：`backend/platform-service/src/test/java/com/smarttesting/platform/service/RegistrationServiceTest.java`

## 一、后端单元测试（7 例，Mockito，DB 全 Mock）

| 编号 | 用例 | 输入 | 预期 |
|---|---|---|---|
| U1 | 两次密码不一致 | password=123456, confirm=654321 | `IllegalArgumentException("两次输入的密码不一致")`，不触碰 UserService/ProjectService |
| U2 | 用户名已存在 | getByUsername 返回用户 | `IllegalStateException("用户名已存在")`，不调用 registerUser |
| U3 | 项目列表全空白 | `["  ", null]` | `IllegalArgumentException("请至少选择一个所属项目")` |
| U4 | 部分项目无效 | 提交 p1,p2，仅 p1 有效 | `IllegalArgumentException("所属项目不存在或已删除，请重新选择")`，不调用 registerUser |
| U5 | 注册成功 | `"  tester01  "` + 项目 `[" p1 ","p2","p1"]` | 用户 role=general/status=1/displayName=tester01；分配 ID 去重为 `["p1","p2"]` |
| U6 | 项目 ID 归一化 | 含 null/空白/重复 | `["p2","p1"]`；null/空列表 → 空 |
| U7 | 密码比对边界 | null/相等/不等 | 仅完全相等返回 true，null 视为不一致 |

## 二、接口实测（本地 platform 实例，端口 18082，直连同一 MySQL）

| 编号 | 步骤 | 预期 |
|---|---|---|
| A1 | `GET /api/platform/auth/register/projects?size=50` 不带任何凭证 | 200，返回 `[{id,name,description}]` |
| A2 | `GET .../register/projects?name=测试` | 200，命中「测试项目1」 |
| A3 | `GET .../register/projects?name=zzz_no_match` | 200，`[]` |
| A4 | `POST .../register` 密码不一致 | 400 `{"error":"两次输入的密码不一致"}` |
| A5 | `POST .../register` projectIds=`["999888777"]` | 400 `{"error":"所属项目不存在或已删除，请重新选择"}` |
| A6 | `POST .../register` username=`a` | 400 `{"errors":["username: username length must be 3-50"]}` |
| A7 | `POST .../register` 合法数据 | 201，role=general、status=1、projectIds 回显 |
| A8 | 重复提交同名 | 409 `{"error":"用户名已存在"}` |
| A9 | 新账号 `POST /auth/login` | 200，返回 token + user |
| A10 | DB 核对 | `users` 有该用户且 password 为 `$2a$10$` 前缀；`user_projects` 有对应 project_id |

## 三、UI 端到端（Playwright，本地 dev 服务 + 18082 实例）

| 编号 | 步骤 | 预期 |
|---|---|---|
| E1 | 打开 `/#/login` | 展示「创建用户」入口 |
| E2 | 点击入口 | 弹出创建用户表单 |
| E3 | 两次密码不一致提交 | 前端提示「两次输入的密码不一致」，不发请求 |
| E4 | 项目选择器输入「测试」 | 远程搜索出「测试项目1」 |
| E5 | 选中项目 | 多选标签回显 |
| E6 | 提交 | 提示「创建成功，请使用新账号登录」 |
| E7 | 提交后 | 弹窗关闭 |
| E8 | 提交后 | 登录框用户名自动回填 |
| E9 | 用同名账号再次注册 | 提示「用户名已存在」（409 文案透出） |

## 四、用户自测项（本次未执行）

| 编号 | 项 | 说明 |
|---|---|---|
| M1 | `npm run build` 前端生产构建 | 开发者自行执行 |
| M2 | 部署后真实环境走一遍注册 + 用新账号登录 | 需先发布后端 jar 与前端 dist |
| M3 | 用新账号访问所选项目（未选中的项目不可见） | 权限过滤回归 |
