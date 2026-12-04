# Evidence: execution-login-override

## 编译与静态检查

- 后端：`mvn -q -pl platform-service -am test -Dtest=NlpParameterizationServiceTest,NlpOptimizeServiceTest,CaseExecutionDefaultLoginTest` 退出码 0
  - `CaseExecutionDefaultLoginTest` Tests run: 6, Failures: 0, Errors: 0
  - surefire 全量汇总：Tests run 238，Failures 0，Errors 0
- 前端：`vue-tsc --noEmit` 退出码 0；`read_lints`（11 个改动文件）0 条诊断
- 前端全量单测：`Test Files 13 passed (13)`，`Tests 184 passed (184)`

## 红灯证据

`candidateAccounts` 实现前运行 `loginAccount.test.ts`：`20 tests | 4 failed`，错误为 `candidateAccounts is not a function`；实现后 20 例全过。

## API 实测（原始输出见 `api-login-override.txt`）

```
== T1 foreign account rejected ==
HTTP 400 {"error":"登录账户不属于当前项目: 2128881068480118785"}
== T2 unknown account rejected ==
HTTP 400 {"error":"登录账户不存在: 999999999999999999"}
== T3 same-project temp account on unbound case: accepted ==
HTTP 200 {"executionId":"9877067e-11c7-44aa-9536-fadaed2cf088","caseId":"2128881342837932033"}
== T4 empty string = no login this time: accepted ==
HTTP 200 {"executionId":"605663db-8ba2-4a27-bb38-bd8254040fe1",...}
== T5 no field = not overridden: accepted ==
HTTP 200 {"executionId":"00b35b6e-3186-4be2-b2f6-005b282df5e3",...}
CASE loginMethodId after T3-T5 (expect empty)=[]
CASE loginMethodId after bind (expect A1)=[2128881068232654850]
== T7 temp A2 / none on a case bound to A1 ==
HTTP 200 {"executionId":"01aa7ae7-fbb9-4e99-bd81-8e37572a44a4",...}
HTTP 200 {"executionId":"e0025f1d-951c-4df7-bee3-50e2faa4760e",...}
CASE loginMethodId after temp overrides (expect A1)=[2128881068232654850]
```

平台日志（`[CaseExecution] Submitting case … loginOverride=`）：

```
loginOverride=999999999999999999   ← T2，校验后返回 400
loginOverride=2128881068324929538  ← T3
loginOverride=                     ← T4
loginOverride=null                 ← T5
loginOverride=2128881068324929538  ← T7
loginOverride=                     ← T8
```

## 引擎侧确认临时账户是否生效

`GET http://localhost:3001/execute/{id}/status`：

| 执行 | 提交方式 | 引擎返回 | 说明 |
|---|---|---|---|
| `9877067e…`（T3） | 未绑定用例 + 临时 A2 | `status=failed`，`登录阶段执行失败: … AI call error … 403 Free quota exhausted` | **走了登录阶段** → 临时账户被使用 |
| `605663db…`（T4） | 空串 | `status=failed`，`failed to call AI model service … 403`（无"登录阶段"字样） | **没有登录阶段** → 不登录生效 |
| `e0025f1d…`（T8） | 已绑定 A1 + 空串 | 同上，无"登录阶段" | 绑定被本次覆盖为不登录 |

失败原因是模型账号额度耗尽（`403 AllocationQuota.FreeTierOnly`），与账户覆盖无关；覆盖是否生效以"是否出现登录阶段"判断。

## 浏览器实测（原始输出见 `e2e-browser.txt`，脚本 `e2e-browser.cjs`，截图在 `screenshots/`）

脚本：真实 Chrome（Playwright，`channel: 'chrome'`），登录走真实接口，数据为真实后端。

```
PASS A1 弹窗默认选中当前生效账户（用例绑定 A1） | 本地 · yan-a1
PASS A1 未改账户时不显示"后续都用这个账户"
PASS A2 候选顺序：不登录 + 本地 a1 + 本地 a2 + CAS a3 | 不登录（直接打开目标网址） ; 本地 · yan-a1 用例绑定 ; 本地 · yan-a2 ; CAS · yan-a3-cas
PASS A2 改了账户后出现"后续都用这个账户"且默认不勾
PASS A3 不勾记住 → 执行请求带临时账户 A2 | {"loginMethodId":"2128881068324929538"}
PASS A3 不勾记住 → 用例绑定仍是 A1 | lm=2128881068232654850
PASS A4 勾记住 → 先把 A2 写回用例绑定 | {"loginMethodId":"2128881068324929538"}
PASS A4 勾记住 → 落库后用例绑定变成 A2 | lm=2128881068324929538
PASS A4 详情页登录标识同步更新
PASS A5 再次打开：默认是 A2，且不再提示记住 | 本地 · yan-a2
PASS A5 A2 一项带"用例绑定"标记 | 本地 · yan-a2 用例绑定
PASS B1 无网址 + 有账户 → 目标网址可留空，弹窗能打开
PASS B2 选"不登录"且无网址 → 拦截并提示，弹窗不关
env put 200 default now 2128881068400427009
PASS C1 环境默认是 CAS → 候选只剩 CAS + 直绑的 A2 | 不登录（直接打开目标网址） ; CAS · yan-a3-cas 环境默认 ; 本地 · yan-a2 用例绑定
SUMMARY 23/23
```

（`SUMMARY 23/23` 含同一脚本里 `optimize-parameter-candidates` 的 8 项断言。）

截图：

- `state-01-confirm-default.png`：弹窗默认选中用例绑定账户
- `state-02-confirm-dropdown.png`：下拉候选与标记
- `state-03-confirm-changed.png`：改账户后出现"后续都用这个账户"
- `state-04-after-execute.png`：提交后的运行日志
- `state-05-nologin-blocked.png`：不登录且无网址被拦截
- `state-06-confirm-env-type.png`：环境默认为 CAS 时候选只剩 CAS + 直绑
