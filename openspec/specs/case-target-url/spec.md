# case-target-url Specification

## Purpose
TBD - created by archiving change login-toggle-and-case-url. Update Purpose after archive.

## Requirements

### Requirement: 用例测试地址

每条用例 SHALL 有一个“测试地址”，保存到 `test_cases.url`，作为执行下发时的权威目标地址，且在保存与执行前为必填。

#### Scenario: 保存测试地址
- **WHEN** 用户在用例详情页填写测试地址并保存
- **THEN** 地址写入该用例的 `url` 字段，重新打开详情页仍可见

#### Scenario: 地址为空时执行
- **WHEN** 测试地址为空且用户点击执行
- **THEN** 阻止执行并提示补全测试地址

### Requirement: 地址自动填充与锁定

当用例绑定的登录方式已启用且缓存状态为已缓存时，测试地址 SHALL 自动取该登录方式的登录地址，并禁止编辑；其余情况开放编辑。

#### Scenario: 登录缓存就绪
- **WHEN** 登录方式启用且缓存已就绪
- **THEN** 测试地址显示登录地址且输入框锁定
- **AND** 保存时该地址仍写入用例 `url`

#### Scenario: 无绑定、禁用或未缓存
- **WHEN** 用例未绑定登录方式，或登录方式被禁用，或缓存未就绪
- **THEN** 测试地址输入框开放编辑，默认带出用例已保存的地址

### Requirement: 执行期地址优先级

下发执行时 SHALL 以用例测试地址优先，仅在为空时回退到脚本内提取的地址；三种执行模式一致。

#### Scenario: NLP / 代码模式
- **WHEN** 用例测试地址非空
- **THEN** 作为目标地址下发，执行机先导航到该地址

#### Scenario: YAML 模式
- **WHEN** 用例测试地址非空且与脚本 `web.url` 不同
- **THEN** 以用例测试地址导航，忽略脚本内地址
- **AND** 若该地址与登录地址相同，仍只导航一次

#### Scenario: 地址为空
- **WHEN** 用例测试地址为空且脚本含 `web.url`
- **THEN** 回退使用脚本内地址，行为与变更前一致

### Requirement: 插件录制带出首页地址

插件录制并推送到平台时 SHALL 把当前页面地址作为用例的测试地址保存。

#### Scenario: 插件推送用例
- **WHEN** 用户用插件录制并通过“合成测试用例”推送到中台
- **THEN** 新建用例的测试地址等于插件弹窗中的地址（默认取当前标签页地址）
