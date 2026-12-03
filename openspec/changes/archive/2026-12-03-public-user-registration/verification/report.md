# 验收报告：public-user-registration（登录页自助创建用户）

## 结论

**实现完成，核心链路已验证通过（后端编译 ✅ / 单测 7/7 ✅ / 接口实测 10 项 ✅ / UI E2E 9 项 ✅ / 前端 lint 零错误 ✅）。
前端生产构建与部署后回归由用户自行执行。**

## 分项结果

| 项 | 结果 | 依据 |
|---|---|---|
| 后端编译 | ✅ | `COMPILE_EXIT=0` |
| 单测 `RegistrationServiceTest` | ✅ 7/7 | `Tests run: 7, Failures: 0` |
| 免鉴权项目模糊搜索 | ✅ | 200 + 最小字段集；中文关键字命中、无匹配返回 `[]` |
| 注册校验分支 | ✅ | 密码不一致 400 / 项目无效 400 / 用户名过短 400 / 重名 409 |
| 注册成功落库 | ✅ | 201 + `role=general,status=1`；DB 中 BCrypt 密码与 `user_projects` 映射均正确 |
| 新账号可登录 | ✅ | `POST /auth/login` 200 + token |
| 登录页创建用户弹窗 | ✅ | Playwright E2E 9/9 PASS（含远程搜索、多选回显、成功提示、用户名回填、409 文案） |
| 前端 lint | ✅ | `read_lints` totalCount=0 |
| 前端生产构建 | ⏸ 未执行 | 用户要求自行测试 |
| 部署后真实环境回归 | ⏸ 待执行 | 需发布 jar + dist |

## 风险与说明

1. **匿名可枚举项目名称**：注册与项目搜索免鉴权是功能前提，若后续收紧安全边界，需改为邀请码/审批制，并在 `SecurityConfig` 收紧白名单。
2. **自注册无审批**：任何人可创建 `general` 账号并访问所选项目数据；如需管控，建议后续加"待审批"状态（`users.status=0` 待管理员启用）。
3. **历史遗留（本次未动）**：`AuthService.login` 中密码比对逻辑仍被注释（任何密码都能登录）。自助注册放大了该问题的暴露面，建议尽快恢复密码校验。
4. 登录页每次访问仍会因 `/api/platform/auth/me` 返回 403 触发「拒绝访问」toast（既有行为，与本次改动无关）。

## 部署清单

- `backend/**` → `mvn -pl platform-service -am package -DskipTests` 后替换服务器 jar / 重建 stp-platform 镜像；
- `frontend/src/**` → `npm run build` 后替换 dist；
- 无 SQL 迁移；执行引擎与插件无改动。
