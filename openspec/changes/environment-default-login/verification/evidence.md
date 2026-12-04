# Evidence: environment-default-login

验证时间：2026-12-04 16:44（本机，平台经 `start-platform.bat` 同参数重启后加载新代码）

## 编译与单测

```
cd backend; $env:JAVA_HOME = $env:JAVA_HOME_11; mvn -q -pl platform-service -am test
exit=0  surefire: tests=205 failures+errors=0
```

红绿证据（U6 清除落库）：
```
red : EnvironmentDefaultLoginTest$Update.emptyClears:145  WantedButNotInvoked
      (updateById 忽略 null 字段，mock mapper 下无法暴露，API 实测 A4/A5 首次执行时发现)
green: Tests run: 12, Failures: 0（EnvironmentDefaultLoginTest）
```

## API 实测输出（经网关 http://localhost:8080/api/platform）

```
PASS  0 prepare login accounts  lm1=2128772416758759425 lm2=2128772417056555009
PASS  1 cross-project default rejected 400  400 {"error":"登录账户不存在或不属于该项目: 2128772417056555009"}
PASS  2 unknown default rejected 400        400 {"error":"登录账户不存在或不属于该项目: no-such-account"}
PASS  3 valid default created               201 env=2128772417706672130
PASS  4a empty string clears                200 {"defaultLoginMethodId":null,...}
PASS  4b omitted field keeps null           200 {"defaultLoginMethodId":null,...}
PASS  4c set again                          200
PASS  5 case falls back to env default login  before= after=2128772416758759425 type=local
PASS  6 delete account clears env refs      delete=204 still=0
PASS  6b no login injected after clear      loginMethod=
cleanup env env-ok-164429
leftover: envs=0 lms=0
```

## 数据库迁移

```
V20261205__environment_default_login_method.sql  (docker exec -i stp-mysql mysql uitest)  exit=0
column present: 1  (information_schema.columns environments.default_login_method_id)
node docker/init-db.js → [init-db] via docker container stp-mysql / schema already complete, skip.
（校验清单已补齐 environments / scheduled_task_* / QRTZ_JOB_DETAILS 等条目，旧库不再被误判）
```
