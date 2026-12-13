# Proposal: plugin-export-dialog-env-advanced

## Why

插件的「生成测试用例」弹窗与平台的执行确认框不一致，用户反馈了三类问题：

1. 字段顺序不合理：登录方式排在测试网址前面，定位精度、执行环境、页面数据、用例名称混在中间；说明文字用灰色小字堆在输入框下面。
2. 选了执行环境后仍要填测试网址和登录方式，而这两项其实已经由环境决定；也无法在插件里新建执行环境。
3. 个别步骤实际已经失败，导出弹窗里却仍然默认勾选。录制时的失败判定依赖页面变化推断，偶尔会漏判；但只要对话区的响应里出现 `Task failed`，这条步骤就一定是失败的。

## What Changes

- **字段顺序**：项目名称、项目目录、执行环境、测试网址、登录方式、用例名称、页面数据（有页面数据时才显示）、测试步骤、高级。
- **高级**：定位精度（Midscene 深度定位、重规划次数）收进「高级」，默认收起，点击展开。
- **说明文字**：弹窗里的灰色说明全部改为标题旁的问号提示（执行环境、测试网址、新建登录账号、页面数据、高级）。
- **执行环境**：
  - 选择已有执行环境后，测试网址与登录方式不再显示，也不参与校验；生成请求只带 `environmentId`，不带 `targetUrl` 与 `loginMethodId`，由平台取环境地址和环境的默认登录账户。
  - 下拉框增加「新建执行环境…」，填写环境名称、环境地址、默认登录账户；点击「生成用例」时先在平台创建该环境，再用它生成用例。
- **步骤勾选**：步骤文本或它在对话区的响应里出现 `Task failed` 时，这条步骤按失败处理，默认不勾选，并标为失败。其余规则不变（已生成过的步骤默认不勾选，正常步骤默认勾选）。
- **打包**：新增 `pack-plugin.ps1`，把插件打包到 `frontend/public/plugin/midscene-extension.zip`。

## Impact

- 插件：`index.html`、`scripts/export-test-case.js`、`scripts/auth.js`（新增 `createEnvironment`）、新增 `scripts/step-status.js`、新增 `tests/step-status.test.js`。
- 平台后端、前端、执行引擎均未改动；使用的接口都是已有的（`POST /api/platform/environments`、`POST /api/platform/execute/create-and-execute`）。
- 兼容：不带 `environmentId` 时请求与原来一致（`loginMethodId` + `targetUrl`）。
- 部署：插件目录需要重新打包并在 Chrome 里重新加载；`frontend/public/plugin/midscene-extension.zip` 随前端 dist 发布。
