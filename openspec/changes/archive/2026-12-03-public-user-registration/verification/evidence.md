# 验证证据：public-user-registration

## 1. 后端编译

```
mvn -q -pl platform-service -am compile -DskipTests
COMPILE_EXIT=0
```
（`JAVA_HOME=C:\Program Files\Java\jdk-11.0.32`，enforcer 要求 JDK 11）

## 2. 单元测试

```
mvn -pl platform-service test -Dtest=RegistrationServiceTest
Tests run: 7, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

## 3. 接口实测（本地 platform 实例 `--server.port=18082`，连接同一 MySQL）

> 说明：Windows 侧无法直接复用 Docker 内 stp-platform（旧镜像），故用新编译 jar 在 18082 起一个临时实例，连同一套 MySQL，验证完已停止进程。

| 用例 | 实测响应 |
|---|---|
| A1 全部项目 | `[{"id":"2090356366750982146","name":"测试项目1","description":""}]` |
| A2 模糊搜索「测试」 | `[{"id":"2090356366750982146","name":"测试项目1","description":""}]` |
| A3 无匹配 | `[]` |
| A4 密码不一致 | `STATUS 400 {"error":"两次输入的密码不一致"}` |
| A5 项目无效 | `STATUS 400 {"error":"所属项目不存在或已删除，请重新选择"}` |
| A6 用户名过短 | `STATUS 400 {"errors":["username: username length must be 3-50"]}` |
| A7 注册成功 | `STATUS 201 {"role":"general","displayName":"reg_auto_092518","id":2,"projectIds":["2090356366750982146"],"username":"reg_auto_092518","status":1,...}` |
| A8 重复用户名 | `STATUS 409 {"error":"用户名已存在"}` |
| A9 新账号登录 | `STATUS 200 {"user":{...},"token":"eyJhbGciOiJIUzI1NiJ9..."}` |
| A10 DB 核对 | `id=2 username=reg_auto_092518 role=general status=1 pw=$2a$10$` + `user_projects: 2 → 2090356366750982146`；UI 注册用户 `id=3 ui_reg_097767` 同样具备映射 |

探测数据（`reg_auto_%`、`ui_reg_%` 用户及其 `user_projects`）已清理，复查 `remain=0`。

## 4. UI 端到端（Playwright + chromium，dev 服务 3000 代理到 18082）

```
PASS 登录页展示「创建用户」入口
PASS 点击后弹出创建用户表单
PASS 密码不一致时前端校验拦截
PASS 输入“测试”后远程模糊搜索出项目 | count=1 first=测试项目1
PASS 多选控件成功选中项目（标签回显） | tags=1
PASS 提交后创建成功提示 | 创建成功，请使用新账号登录
PASS 弹窗关闭（创建成功）
PASS 登录框自动回填新用户名 | value=ui_reg_097767
PASS 重复用户名展示“用户名已存在” | 用户名已存在
```

截图：`logs/verify-ui-search.png`（模糊搜索下拉）、`logs/verify-ui-success.png`（创建成功）、`logs/verify-ui-duplicate.png`（409 文案）。

## 5. 前端静态检查

```
read_lints（views/login/index.vue、api/auth.ts、api/axios.ts）→ totalCount = 0
```

## 6. 未执行 / 待用户验证

- `npm run build`（用户明确表示自行测试，未执行）；
- 部署后真实环境注册与登录（需先发布 jar + dist）；
- 权限回归（新账号只能看到所选项目）。
