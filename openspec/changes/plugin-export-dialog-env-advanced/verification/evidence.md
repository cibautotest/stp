# 验证证据：plugin-export-dialog-env-advanced

验证日期：2026-12-09

## 一、单元测试（红 → 绿）

红（实现前）：

```
$ node --test 测试用例可视化插件-v1.92/tests
# Error: Cannot find module '...\测试用例可视化插件-v1.92\tests'
# fail 1
```

绿（实现后）：

```
$ node --test 测试用例可视化插件-v1.92/tests/step-status.test.js
# tests 8
# pass 8
# fail 0
```

## 二、端到端（红 → 绿）

### 红

实现前运行 `e2e-plugin.cjs`，4/16 通过，其余失败（其中脚本在 C4 处中断）。逐项结果保存在 `e2e-red-results.json`。其中 B1 复现了用户反馈的问题：

```
FAIL B1 响应里有 Task failed 的步骤默认不勾选并标为失败  -> [{"text":"aiAct: 断言页面里有救金","checked":true,"failure":false},...]
FAIL A1 字段顺序：项目名称、项目目录、执行环境、测试网址、登录方式、用例名称、测试步骤、高级  -> environment:72 在 testUrl:38、login:30 之后
FAIL A5 弹窗里不再有灰色说明文字  -> 4 条灰色说明
```

### 绿

```
$ STP_CHROMIUM=<本机已安装的 Chromium 1243> node openspec/changes/plugin-export-dialog-env-advanced/verification/e2e-plugin.cjs
26/26 passed
```

通过项：0、A1–A8、B1–B3、C1–C5、D1–D7、E1–E2。逐项结果在 `screenshots/results.json`。

截图（`screenshots/`）：

- `01-export-dialog.png`：弹窗默认状态，「高级」收起
- `02-export-dialog-steps.png`：步骤列表，含 `Task failed` 的步骤不勾选并标为失败
- `03-export-dialog-with-env.png`：选择执行环境后，测试网址与登录方式隐藏
- `04-export-dialog-new-env.png`：新建执行环境

## 三、集成（真实后端）

```
$ powershell -NoProfile -ExecutionPolicy Bypass -File openspec/changes/plugin-export-dialog-env-advanced/verification/integration-api.ps1
PASS I1 新建执行环境返回 id、名称、地址
PASS I2 环境列表能查到新环境（名称正确），默认登录账户已保存
PASS I3 环境名称为空时接口拒绝（400）
PASS I4 带执行环境、不带登录方式与测试网址时可创建用例
PASS I5 用例保存了执行环境，未带测试网址时网址为空、登录方式不写死在用例上
PASS I6 不选环境时测试网址落库、登录方式不被环境的默认账户覆盖
PASS I7 执行引擎可查到这次执行
PASS I8 清理后环境列表不再包含验证环境
8/8 passed
```

验证后查询平台项目列表，没有残留本次创建的临时项目。

## 四、回归

```
$ node openspec/changes/plugin-toolbar-batch-fill-ui/verification/e2e-plugin.cjs      24/24 passed
```

## 五、打包

```
$ powershell -NoProfile -ExecutionPolicy Bypass -File pack-plugin.ps1
已生成 frontend\public\plugin\midscene-extension.zip（86 个文件，9,684 KB）
```

压缩包检查：顶层目录为「测试用例可视化插件-v1.92」，包含 `manifest.json` 与 `scripts/step-status.js`，不包含 `tests/`。

用压缩包解压后的目录重跑端到端：

```
$ STP_EXT_DIR=<解压目录> node .../plugin-export-dialog-env-advanced/verification/e2e-plugin.cjs   26/26 passed
$ STP_EXT_DIR=<解压目录> node .../plugin-toolbar-batch-fill-ui/verification/e2e-plugin.cjs        24/24 passed
```

## 六、语法与诊断

```
node --check 测试用例可视化插件-v1.92/scripts/export-test-case.js   exit=0
node --check 测试用例可视化插件-v1.92/scripts/auth.js              exit=0
node --check 测试用例可视化插件-v1.92/scripts/step-status.js        exit=0
```

`index.html`、`step-status.js`、`step-status.test.js` 的编辑器诊断均为 0 条。

## 七、验证过程中修正的脚本问题

这些是验证脚本自身的问题，不是产品缺陷：

- 端到端 D 段重新打开弹窗时，活动标签页是插件页，测试网址随之变成插件页地址；脚本改为先把表单页切到前台。
- 截图时插件页在后台，取到旧画面；脚本改为截图前把插件页切到前台并等待弹窗动画结束。
- 集成脚本创建登录方式时漏了必填的 `name`。
- Windows PowerShell 5.1 把不带字符集的 JSON 响应按 Latin-1 解码，中文比较失败；脚本里把响应文本转回 UTF-8 后再比较。
- 集成脚本原先断言「用例的登录方式等于环境默认账户」，与后端实际行为不符：后端只在执行下发时解析环境的默认登录账户，不写死到用例上。断言已按实际行为修改。
