# Verification: case-detail-focus-layout

## 单元测试（Vitest）

位置：`frontend/src/utils/detailLayout.test.ts`（7 条）

| 用例 | 覆盖点 | 预期 |
|---|---|---|
| clampSplitRatio 宽屏范围 | 0.2 → 0.3；0.8 → 0.7；0.42 保持 | 30%–70% 限制生效 |
| clampSplitRatio 左栏最小宽度 | usableWidth=750，ratio=0.3 | 结果 = 320/750 |
| clampSplitRatio 右栏最小宽度 | usableWidth=750，ratio=0.7 | 结果 = 1 - 360/750 |
| clampSplitRatio 约束冲突 | usableWidth=600 | 回退 0.5 |
| clampSplitRatio 非法输入 | NaN / 0 / 负数宽度 | 回退 0.5 |
| nextSplitRatio 拖拽换算与约束 | ±100/1000；±500/1600 | 0.6、0.4、0.7、0.3 |
| nextSplitRatio 非法宽度 | usableWidth=0 | 回退 0.5 |

## Playwright 交互实测（详情页实测）

探测用例：`2135043420102561793`（`probe-detail-layout`，验收后已 DELETE 清理）。
环境：Vite dev server `http://localhost:3000`，网关 8080 / platform 8081；Chrome headless。

### 主流程（30 项全部通过，日志见 `playwright-log.json`）

| 编号 | 验收点 | 预期结果 |
|---|---|---|
| P01 | 默认收起 | `.script-pane` 宽度 0，无 `.split-divider`，右侧 `.script-handle` 可见 |
| P02 | 顶部结构 | 顶部存在环境下拉与用例变量按钮；无描述区页签与环境行 |
| P03 | 操作顺序 | `[环境] → 执行配置 → 用例变量 3 → 执行 → 保存 → 更多` |
| P04 | 收起态错误角标 | 无效脚本使 `.handle-err` 显示 `1` |
| P05 | 内容限宽居中 | `.desc-inner` 宽度 960px 且 x 坐标大于描述卡片 x |
| P06 | 展开 50/50 | 左 561px / 右 561px，比例 0.5 |
| P07 | 展开态控件 | 标签隐藏，分隔线与折叠按钮出现 |
| P08 | 拖拽调宽 | 拖动 +150px 后比例由 0.5 变为约 0.366，在 30%-70% 内 |
| P09 | 双击复位 | 比例恢复 0.5 |
| P10 | 脚本编辑未保存 | Playwright 页签编辑后出现 `.dirty-flag` |
| P11 | 收起宽度清零 | 折叠后 `.script-pane` 宽度 0 |
| P12 | 收起态未保存圆点 | `.handle-dirty` 出现 |
| P13 | 状态保留 | 再次展开仍在 Playwright 页签且编辑文本保留 |
| P14 | 变量抽屉打开 | 抽屉宽 840px，展示已有 3 个变量 |
| P15 | 初始不误标未保存 | 打开抽屉无 dirty 标记、底部「已保存」、保存按钮禁用 |
| P16 | 编辑后未保存 | 新增变量后头部显示「4 个变量 未保存」 |
| P17 | 未保存关闭三选 | 弹出「用例变量未保存」确认框，含 取消 / 不保存 / 保存并关闭 |
| P18 | 取消关闭 | 确认框关闭，抽屉与新增行保留 |
| P19 | 不保存关闭 | 抽屉关闭 |
| P20 | 不保存回退 | 重新打开仅剩 3 行，新增项被丢弃 |
| P21 | 抽屉保存 | PUT 200，响应 caseVariables 含新增项，抽屉仍打开 |
| P22 | 保存后状态 | dirty 标记清除，底部「已保存」 |
| P23 | 保存并关闭 | PUT 成功后抽屉关闭 |
| P24 | 顶部变量数量 | 按钮显示 `用例变量 5` |
| P25 | 页面脏状态红点 | 修改测试地址后顶部保存按钮仅出现红色 `.dirty-dot`，文案仍为「保存」，无 `is-dirty` 高亮与「未保存」文字 |
| P26 | 路由离开确认 | 点击返回弹出「未保存提醒」，含 留在此页 / 离开 |
| P27 | 取消离开 | 选择「留在此页」后 URL 仍为详情页 |
| P28 | 1366 宽度 | 操作区右边界 1323 ≤ 1366，左侧 `.who` 宽 609px |
| P29 | 1280 宽度 | 操作区右边界 1238 ≤ 1280 |
| P30 | 窄屏覆盖式 | 900x800 下分隔线 display:none，`.script-pane` position:absolute、宽 720px |

### 生成脚本自动展开（3 项全部通过，日志见 `playwright-generate-log.json`）

通过 Playwright `page.route` 拦截 `/api/platform/cases/nlp-to-yaml/stream` 返回合法 `chunk` / `complete` SSE（未调用真实大模型），走真实弹窗确认与 `PUT /cases/{id}` 回写：

| 编号 | 验收点 | 预期结果 |
|---|---|---|
| G01 | 生成前收起 | 面板 `is-code-open=false`，宽 0 |
| G02 | 确认后自动展开 | 回写成功后面板 `is-code-open=true`、宽 561px、visibility visible、弹窗关闭 |
| G03 | 切到 YAML 页签 | 当前页签为「YAML 脚本」且显示新生成内容 |

### 截图证据

- `shots/01-default-collapsed-1440x900.png` 默认收起 + 顶部操作区
- `shots/02-code-expanded-50-50-1440x900.png` 50/50 展开
- `shots/03-collapsed-dirty-badge-1440x900.png` 收起态脚本未保存圆点
- `shots/04-vars-drawer-1440x900.png` 用例变量抽屉初始已保存态
- `shots/05-vars-unsaved-close-confirm-1440x900.png` 未保存关闭三选确认
- `shots/06-url-dirty-save-highlight-1440x900.png` 顶部保存按钮未保存红点（按钮文案仍为「保存」）
- `shots/07-topbar-1366x768.png` 1366 宽度
- `shots/08-topbar-1280x720.png` 1280 宽度
- `shots/09-narrow-overlay-900x800.png` 窄屏覆盖式
- `shots/10-generated-auto-expanded-yaml-1440x900.png` 生成脚本后自动展开并切到 YAML

## 样式调整复验（2026-12-22）

- 收起按钮样式：Playwright 读取 `getComputedStyle`：`background rgb(77, 107, 254)`、`color rgb(255, 255, 255)`、宽 24px，为实心品牌蓝。
- 保存按钮脏状态：修改地址后 `.dirty-dot` 存在，背景 `rgb(214, 69, 69)`；保存按钮文本为「保存」，无 `is-dirty` 类与「未保存」文字。
- 已刷新截图 `02`（蓝底白箭头收起按钮）与 `06`（保存红点）。
