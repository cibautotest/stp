# Proposal: 登录方式启停开关与用例测试地址

## 背景 (Why)

三处现状阻碍了“自建登录脚本”与“地址可控”两个场景：

1. **登录方式无法停用**：只要用例绑定了登录方式，平台就会注入统一登录阶段（`CaseExecutionService` 每次从 `login_methods` 表重新查询并下发 `LoginMethodPayload`）。用户在 NLP/脚本里自己写登录步骤时，会出现“平台先登录一次、脚本又登录一次”，页面上下文错乱。
2. **用例没有可信的目标地址**：`test_cases.url` 是死字段——只被复制进报告表，从不参与执行下发；NLP/CODE 模式的 `targetUrl` 靠从 YAML 正则提取 `web.url`，YAML 模式则完全依赖脚本内的 `web.url`。插件录制虽然在请求体里带了 `targetUrl`，但创建用例时没有落库，用例再次执行就丢了这个地址。
3. **更新登录方式必然 400**：`LoginMethodController.update` 直接用带 `@NotBlank` 的实体做请求体，而前端更新时只传业务字段，Spring 在进入方法前就以 `{"errors":["projectId: projectId is required"]}` 拒绝。

## 变更内容 (What Changes)

- **登录方式启停**：`login_methods` 增加 `enabled`（默认启用）。禁用后平台不再注入登录负载，登录完全由用例自己的描述或脚本完成；NL​P 中的登录前缀也不再被剥离。
- **用例测试地址**：详情页提供“测试地址”输入框，作为必填项保存到 `test_cases.url`，并成为下发执行时的权威地址（NLP/CODE/YAML 三种模式都生效，YAML 模式优先于脚本内 `web.url`）。
- **地址自动填充**：用例绑定的登录方式**已启用且缓存已就绪**时，测试地址自动取登录方式的登录地址并锁定不可编辑；未绑定、禁用或未缓存时开放编辑。
- **插件录制带地址**：创建即执行链路把请求体的 `targetUrl` 落入 `test_cases.url`，插件录制时从当前标签页取到的地址由此持久化。
- **修复更新登录方式 400**：`projectId` 的必填校验从实体移到创建入口，更新时缺省则沿用原值。

## Capabilities

### New Capabilities

- `login-method-toggle`：登录方式的启用/禁用，及其对执行下发的影响。
- `case-target-url`：用例测试地址的采集、自动填充与执行期生效规则。

### Modified Capabilities

- `case-detail-page`：详情页新增测试地址输入与控制规则；登录方式标签需体现禁用态。

## 影响

- **后端**：新增迁移 `login_methods.enabled`；`LoginMethod` 实体、`LoginMethodService`（校验迁移）、`LoginMethodController`（无接口变化）、`CaseExecutionService`（登录注入判断 + 地址优先级）、`CreateAndExecuteService`（地址落库 + 登录注入判断）。
- **执行引擎**：`yaml-runner` 的 YAML 模式改为“`targetUrl` 优先于脚本 `web.url` 导航”。
- **前端**：详情页测试地址输入框与登录方式启用开关；`CaseMetaBar` 显示禁用态。
- **插件**：无需改代码——录制时已把当前标签页地址作为 `targetUrl` 提交，本次由后端落库生效。
- **兼容性**：存量登录方式 `enabled` 默认 1，行为不变；存量用例 `url` 为空时下发仍回退 YAML 提取，行为不变。
