# 验证证据：plugin-toolbar-batch-fill-ui

## 一、语法校验

```
node --check 测试用例可视化插件-v1.92/scripts/export-test-case.js   exit=0
node --check 测试用例可视化插件-v1.92/static/js/index.ac5049b9.js  exit=0
```

`index.html` 编辑器诊断为 0 条。

## 二、插件端到端

```
STP_CHROMIUM=<本机已安装的 Chromium 1243>
node openspec/changes/plugin-toolbar-batch-fill-ui/verification/e2e-plugin.cjs
```

结果 24/24 通过（2026-12-09）：

```
PASS 0 插件加载后进入就绪状态，「批量填写数据」按钮可用
PASS 1.1 工具栏分为两行
PASS 1.2 第一行：插件标题、用户、登出
PASS 1.3 第二行：批量填写数据、清空、导出步骤
PASS 1.4 随机数按钮与弹窗已移除
PASS 1.5 第一行内容在第二行按钮上方（不重叠）
PASS 2.1 读取当前页面表单：分组名取网址路径
PASS 2.2 识别出已填写的 6 个字段（空输入框、搜索框、隐藏域不读取）
PASS 2.3 重要说明醒目展示在弹窗顶部
PASS 2.4 标题、数据分组、字段名旁各有一个问号提示
PASS 2.5 字段名表头不再带括号说明
PASS 2.6 数据分组、读取本页表单、添加字段在同一行，数据分组最宽
PASS 2.7 「应用 JSON」按钮已移除
PASS 2.8 窄视口下弹窗不超出窗口、内容不横向溢出
PASS 2.9 窄视口下字段表改为两行卡片，各控件不被截断
PASS 3.1 删字段、改取值后 JSON 预览同步
PASS 3.2 JSON 有误时保存被拦截并提示
PASS 3.3 保存时自动应用 JSON：分组与取值按 JSON 保存
PASS 3.4 生成批量填写步骤，取值用 ${分组.变量} 引用
PASS 4.1 导出弹窗「Midscene 深度定位」默认勾选
PASS 4.2 导出请求带 deepLocate=true
PASS 4.3 导出请求带执行环境与 midsceneJson
PASS 5.1 未手动设置过时，playground 的 Deep Locate 默认开启
PASS 5.2 用户手动关闭过时，Deep Locate 保持关闭
```

截图（`screenshots/`）：

- `01-toolbar.png`：工具栏两行
- `02-batch-fill-dialog.png`：弹窗，1080px 宽
- `03-batch-fill-dialog-narrow.png`：弹窗，420px 宽（两行卡片）
- `results.json`：逐项结果

改动前基线：上一版脚本 `plugin-json-injection/verification/e2e-plugin.cjs` 23/23 通过。

## 三、未验证项

- 没有在真实的 Chrome 侧边栏里手动操作验证，只在 Playwright 的 Chromium 里把插件页面当作标签页打开，并模拟了 420px 与 1080px 两种宽度。
- 没有用真实模型跑深度定位，只验证了开关默认值与请求字段。
- 深色模式只写了样式，没有截图对比。
- `start-platform.bat` 超时分支里改了日志路径，没有重新触发超时来验证。

## 四、深度定位排查记录

以下为回答「平台与插件的深度定位是否同一逻辑、为什么偏移」时在代码中确认的事实。

1. 三处开关，同一个 Midscene 参数 `deepLocate`：
   - 平台执行确认框的「深度定位」与插件导出弹窗的「Midscene 深度定位」都通过请求字段 `deepLocate` 传给执行引擎，由 `mergeAgentTuning` 合并（请求优先于 YAML 的 `agent:` 段）后传给 `PlaywrightAgent`（`execute-service/src/core/yaml-runner.ts`、`models/test-case.ts`）。
   - 插件 playground 菜单的「Deep Locate」由 Midscene 界面直接读取，状态存 `localStorage` 的 `midscene-deep-locate`。
2. 版本不同：执行引擎用 `@midscene/web` 1.12.2，插件内置 Midscene 1.92。
3. 平台登录阶段没有带深度定位：`yaml-runner.ts` 的 `runLoginStage` 创建登录 agent 时只传了 `generateReport` 与 `cache`，没有传 `deepLocate` 与 `replanningCycleLimit`。
4. 深度定位的作用（Midscene 1.92 代码）：未开启时直接在整张截图上定位元素；开启时先找出元素所在区域，再在该区域内定位。重规划次数默认 20。
5. 视口不同：平台 NLP 模式没有设置视口（Playwright 默认 1280×720），YAML 模式默认 1280×960（可由 `web.viewportWidth/Height` 指定）；插件里操作的是用户当前的真实浏览器标签页。
