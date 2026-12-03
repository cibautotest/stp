# 验证证据：login-toggle-and-case-url

执行时间：2026-11-25

## 1. 数据库迁移

```
docker exec <mysql容器> mysql -uroot uitest -e "ALTER TABLE login_methods ADD COLUMN enabled TINYINT(1) NOT NULL DEFAULT 1 AFTER cache_status;"
alter_exit=0

SHOW COLUMNS FROM login_methods LIKE 'enabled';
Field    Type       Null  Key  Default  Extra
enabled  tinyint(1) NO         1
```

## 2. 后端编译与单测

```
cd backend; mvn -q -pl platform-service -am compile -DskipTests
exitCode = 0

cd backend; mvn -q -pl platform-service -am test
exitCode = 0

Test set: LoginMethodValidationTest        Tests run: 2,  Failures: 0   ← 新增
Test set: CaptchaServiceTest               Tests run: 6,  Failures: 0
Test set: CaseExecutionServiceTest         Tests run: 15, Failures: 0   ← 新增 2 项，修正 1 项行为断言
Test set: CaseExecutionUrlTest             Tests run: 5,  Failures: 0   ← 新增
Test set: LoginMethodServiceTest           Tests run: 5,  Failures: 0   ← 既有，未改动
Test set: LoginMethodServiceUpdateTest     Tests run: 3,  Failures: 0   ← 新增
Test set: RegistrationServiceTest          Tests run: 7,  Failures: 0
Test set: TestCaseServiceTest              Tests run: 3,  Failures: 0
合计 46 项，0 失败
```

行为变更相关断言（`CaseExecutionServiceTest`）：

- 原断言：`YAML 模式不提取 targetUrl` → `preview.getTargetUrl()` 为 null
- 新断言：YAML 模式同样下发 `targetUrl`（用例地址优先、回退脚本 `web.url`）

首次运行该测试时因现实行为变更失败（`expected: null but was: "https://app.example.com/home"`），确认变更生效后更新断言。

## 3. 执行引擎

```
cd execute-service; npx tsc --noEmit
exitCode = 0
```

## 4. 前端

```
cd frontend; npx vue-tsc --noEmit
改动文件命中错误：0（views/detail/index.vue、components/detail/*、api/cases.ts、types/index.ts）

cd frontend; npm run build
✓ built in 46.43s
exitCode = 0
```

过程中修正的类型问题：`TestCase` 接口缺 `url` 字段（后端实体已有，前端类型未声明），补齐后消除 4 条错误。

## 5. 插件侧核查（未改代码）

`测试用例可视化插件-v1.92/scripts/export-test-case.js`：

- `#midscene-test-url` 输入框存在，`showModal(freshUrl)` 用当前标签页地址回填；
- 提交校验要求 `testUrl` 非空（第 1058 行）；
- `POST /api/platform/execute/create-and-execute` 请求体已带 `targetUrl`（第 1236 行）。

结论：插件无需改动；本次后端落库后，录制生成的用例才真正带上首页地址。

## 6. 未完成的验证

- **API 实测未做**：后端 `platform-service` 运行在 Docker 容器内（8080/8081 由容器经 wslrelay 转发），本地代码改动不会热生效；重启容器会中断当前正在使用的环境，故未执行。根因验证改由 `LoginMethodValidationTest` 覆盖。
- MT-01 ~ MT-10 手工用例需部署后在浏览器执行。

## 7. 部署后可直接执行的 API 复现命令

```powershell
# 1) 更新登录方式（不带 projectId）应返回 200，而非 {"errors":["projectId: projectId is required"]}
$body = '{"id":"<methodId>","type":"local","name":"local登录-u1","loginUrl":"https://sso.example.com/login","username":"u1","password":"pwd","enabled":1}'
Invoke-RestMethod -Method Put -Uri 'http://10.3.71.x:8080/api/platform/login-methods/<methodId>' `
  -Headers @{ Authorization = "Bearer $token" } `
  -ContentType 'application/json' `
  -Body ([System.Text.Encoding]::UTF8.GetBytes($body))

# 2) 创建用例带 url，且可读回
#    POST/PUT /api/platform/cases  body 含 "url":"https://case.example.com/page"
#    GET  /api/platform/cases/{id}  → 响应中 url 与提交值一致
```
