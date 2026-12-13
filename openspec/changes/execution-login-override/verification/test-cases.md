# Test Cases: execution-login-override

验收数据：项目 A（`2128679162344361986`，环境 `sit`）下本地账户 A1 / A2、CAS 账户 A3；项目 B 下本地账户 B1；验收用例 C1（有测试地址）、C2（绑定 A1、无测试地址）。

## 单元测试（红 → 绿）

| 用例 | 位置 | 覆盖点 |
|---|---|---|
| overrideUsesGivenAccount | `backend/.../service/CaseExecutionDefaultLoginTest.java` | 临时账户优先于用例直绑与环境默认 |
| overrideNoneSkipsLogin | 同上 | 空串 = 不注入登录负载 |
| overrideRejectsUnknownOrForeignAccount | 同上 | 未知账户 / 外项目账户 → `IllegalArgumentException` |
| loginDecision ×7 | `frontend/src/utils/loginAccount.test.ts` | 未改 / 临时改 / 不登录 / 记住 / 固定环境默认 / 记住不登录的两种情形 |
| candidateAccounts ×4（先失败后实现） | 同上 | 按环境登录类型筛选、无默认列全部、生效账户必在候选 |

## 接口实测（`POST /api/platform/execute/cases/{id}`）

| 编号 | 步骤 / 输入 | 预期 | 结果 |
|---|---|---|---|
| T1 | `loginMethodId = B1`（外项目） | 400 `登录账户不属于当前项目` | 通过 |
| T2 | `loginMethodId = 999…`（不存在） | 400 `登录账户不存在` | 通过 |
| T3 | 未绑定用例 + `loginMethodId = A2` | 200 返回 executionId；用例绑定仍为空 | 通过 |
| T4 | `loginMethodId = ""` | 200；引擎侧无登录阶段 | 通过 |
| T5 | 不带字段 | 200；`loginOverride=null` | 通过 |
| T6 | `PUT /cases/{id}` 绑定 A1 | 读回为 A1（"记住"即走这一步） | 通过 |
| T7 | 已绑定 A1 + 临时 A2 / 空串 | 200；绑定仍为 A1 | 通过 |

## 浏览器实测（真实 Chrome，真实后端 + 引擎）

| 编号 | 步骤 / 输入 | 预期 | 结果 |
|---|---|---|---|
| A1 | 打开 C1 的"确认执行" | 默认选中 A1；不显示"后续都用这个账户" | 通过 |
| A2 | 展开下拉 | 不登录 / 本地 A1（用例绑定）/ 本地 A2 / CAS A3 | 通过 |
| A3 | 选 A2、不勾记住、确认 | 请求体 `loginMethodId=A2`；绑定仍为 A1 | 通过 |
| A4 | 选 A2、勾记住、确认 | 先 `PUT` 绑定 A2，再执行；落库为 A2；详情页标识更新 | 通过 |
| A5 | 再次打开 | 默认 A2，带"用例绑定"，不再提示记住 | 通过 |
| B2 | C2 选"不登录"并确认 | 提示"必须有目标网址"，弹窗不关 | 通过 |
| C1 | 环境 `sit` 默认账户设为 A3 后打开 | 候选：不登录 / CAS A3（环境默认）/ 本地 A2（用例绑定） | 通过 |

未覆盖：禁用账户被选为临时账户（沿用既有"跳过统一登录"语义，未单独实测）。
