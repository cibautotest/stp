# Tasks: case-detail-focus-layout

- [x] 1. 新增 `frontend/src/utils/detailLayout.ts` 与 `detailLayout.test.ts`（50/50、30%-70%、左右最小像素 320/360、约束冲突回退 50/50、拖拽换算）
- [x] 2. `EnvironmentSelect.vue` 支持 `width` prop；`CaseMetaBar.vue` 重排顶部：[环境] → 执行配置 → 用例变量 → 执行（停止）→ 保存 → 更多，压缩按钮内边距，保存按钮有改动时右上角显示红点
- [x] 3. 详情页移除描述区页签与环境行；用例变量改为右侧抽屉，底部保存只提交用例变量，未保存关闭三选确认（保存并关闭 / 不保存 / 取消）
- [x] 4. 修复 `CaseVariablesEditor` 隐藏 JSON 编辑器首次解析回调导致初始误标未保存的问题
- [x] 5. 详情页描述/脚本改为 flex 双栏：默认收起、右侧竖排脚本标签（错误角标与未保存圆点）、展开 50/50、拖拽调宽（30%-70% + 最小宽度、双击复位）、无状态记忆、窄屏覆盖式、收起保持挂载
- [x] 6. `ScriptPanel` 增加收起按钮（实心品牌蓝 + 白色箭头，`flex: 0 0 auto`）、`collapsible` prop 与 `setActiveTab` 暴露；描述内容区 960px 居中、测试地址紧凑化
- [x] 7. 实现离开页面/刷新未保存提醒；生成脚本回写成功后自动展开并切到 YAML 页签
- [x] 8. 验证：`vue-tsc --noEmit`、`vitest run`、`npm run build`、IDE 诊断、Playwright 交互实测（含生成脚本 mock SSE 验证），写入 `verification/` 并清理探测数据
