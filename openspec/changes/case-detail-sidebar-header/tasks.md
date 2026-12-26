# Tasks: case-detail-sidebar-header

- [x] 1. 新增 `utils/caseDirectory.ts` + `caseDirectory.test.ts`（目录路径拼接、缺失父目录、成环保护）
- [x] 2. 新增 `CaseInfoSidebar.vue` 并在 detail 组件桶导出：名称/目录/创建/更新/最近执行/状态 + 眼睛图标，占满高度，可收起展开（默认展开）
- [x] 3. 重写 `CaseMetaBar.vue`：第一行复制 ID 按钮 + 完整用例名称（可换行/内联编辑）；第二行全部操作按钮（去掉更多），保存按钮保持红点
- [x] 4. 登录选项改为下拉框（环境下拉同形态）：免登录/环境默认选项、登录方式列表带缓存标签、末项登录方式管理；切换即保存绑定
- [x] 5. 详情页接入左侧栏与两行主区骨架；并行加载目录；新增 `directoryName`；`TestCase` 增加 `updatedAt` 并在刷新/改名后同步
- [x] 6. 验证：`vue-tsc --noEmit`、`vitest run`、`vite build`、IDE 诊断、Playwright 交互实测（20 项）并留存截图日志，清理探测用例与临时脚本
