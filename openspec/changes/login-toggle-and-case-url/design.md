# Design: 登录开关与测试地址

## D1 登录方式启停：在“下发时跳过”，不在“绑定时禁止”

`login_methods.enabled`（TINYINT，默认 1）只影响执行下发，不改变用例与登录方式的绑定关系：

- 启用（1）：保持现状，`CaseExecutionService` / `CreateAndExecuteService` 注入 `LoginMethodPayload`，并按原逻辑剥离 NLP 中残留的登录前缀；
- 禁用（0）：**不注入** payload，等同于免登录下发；因此 NLP 里的登录步骤不会被剥离，由脚本自行执行。

理由：绑定关系承载的是“这个用例属于哪个账号体系”，禁用只是临时关掉平台代登录，重新启用不需要重新绑定。

代价：禁用时若用例 NLP 里没有登录步骤，执行会停在未登录页面——这是用户显式选择的行为，界面需给出提示。

## D2 测试地址：`test_cases.url` 升级为执行期权威地址

下发优先级：

| 模式 | 地址来源（新） | 原行为 |
|---|---|---|
| NLP / CODE | `test_cases.url` → 回退 YAML `web.url` 提取 | 仅 YAML 提取 |
| YAML | `test_cases.url` → 回退脚本 `web.url`（由引擎处理） | 仅脚本 `web.url` |

实现：`CaseExecutionService.buildExecuteRequest` 统一 `resolveTargetUrl(caseUrl, yamlScript)`，三种模式都设置 `targetUrl`；引擎 `yaml-runner.run` 改为 `navUrl = targetUrl || web.url`，并保持“与登录地址相同则跳过重复导航”的既有语义。

理由：地址是“去哪测”的硬信息，散落在脚本正文里既不可校验也不可复用；提到用例字段后，必填校验、自动填充、报告引用都有单一事实源。

风险：YAML 模式行为变化——若 `url` 与脚本 `web.url` 不一致，以 `url` 为准。存量用例 `url` 为空，仍走脚本，不受影响。

## D3 地址自动填充与锁定规则

前端计算：

```
locked = 登录方式存在 && enabled && cacheStatus === 'cached'
url 输入框 = locked ? 登录方式.loginUrl : 用户输入(默认 test_cases.url)
可编辑 = !locked
```

- 锁定态保存时仍把 `loginUrl` 写入 `test_cases.url`，保证后端拿到地址；
- 登录方式换绑/启停/缓存状态变化后重新计算；
- 无论锁定与否，保存与执行前都做非空校验（必填）。

选择“缓存已就绪才锁定”的理由：未缓存时登录地址可能还在调整，锁死会让用户无法修正；已缓存说明登录链路验证过，地址可信。

## D4 更新登录方式的 400 修复

根因：`LoginMethodController.update` 用实体做请求体，`projectId` 带 `@NotBlank`，更新时前端不传该字段。

修法（双保险）：
1. 实体 `projectId` 移除 `@NotBlank`，改为在 `LoginMethodService.createMethod` 内校验非空（`IllegalArgumentException` → 400 `{"error": ...}`，与现有错误风格一致）；
2. 前端更新登录方式时带上 `projectId`，减少对后端宽松校验的依赖。

不引入 DTO 的理由：该控制器全量接口都用实体收发（历史形态），本次只修校验位置，避免顺手重构扩大回归面。

## D5 插件录制地址

插件 `export-test-case.js` 已把 `targetUrl`（当前激活标签页地址，排除 `chrome://`）放进 `POST /execute/create-and-execute` 请求体。本次仅需后端创建用例时 `testCase.setUrl(targetUrl)`，插件零改动。

## 验证策略

- 后端：新增静态方法 `resolveTargetUrl` / `isLoginEnabled`，JUnit 覆盖“用例地址优先 / 回退 YAML / 都为空”；`LoginMethodService` 覆盖“更新缺 projectId 不抛错且沿用原值”。
- 引擎：`npx tsc` 通过；YAML 模式地址优先级由代码审查 + 端到端冒烟覆盖。
- 前端：`vue-tsc` + `npm run build`；详情页手工用例见 `verification/test-cases.md`。
- API 实测：更新登录方式不带 projectId 应返回 200（当前 400 的复现点）。
