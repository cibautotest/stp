# Tasks: public-user-registration

- [x] 1. 后端模型：`RegisterRequest`（用户名/密码/确认密码/项目列表校验）+ `ProjectOptionResponse`
- [x] 2. 后端服务：`RegistrationService`（密码一致性、用户名唯一、项目有效性、默认 general/启用、同事务创建）
- [x] 3. 后端查询：`ProjectService.searchActive` / `listActiveByIds`；`UserService.registerUser`
- [x] 4. 后端端点：`POST /auth/register`、`GET /auth/register/projects`；`SecurityConfig` 白名单
- [x] 5. 后端单测：`RegistrationServiceTest` 7/7 通过
- [x] 6. 后端编译：`mvn -q -pl platform-service -am compile -DskipTests` COMPILE_EXIT=0
- [x] 7. 前端 api：`api/auth.ts` 注册与项目搜索；`api/axios.ts` 409 文案
- [x] 8. 前端页面：登录页「创建用户」入口 + 弹窗（密码二次确认、项目远程模糊搜索多选、已选项回显）
- [x] 9. 前端 `read_lints`：登录页与两个 api 文件零错误
- [x] 10. 接口实测（本地 18082 实例）：搜索/成功注册/重复用户名/密码不一致/无效项目
- [x] 11. UI 验收（Playwright，dev 服务 + 本地实例）：9 项全部 PASS
- [ ] 12. 前端 `npm run build`（用户自测，未执行）
- [ ] 13. 部署：platform-service jar + 前端 dist（待用户执行）
