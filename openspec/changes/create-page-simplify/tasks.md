# Tasks: create-page-simplify

## 实现

- [x] 1. `api/nlp.ts`：统一优化接口封装（`full` / `rewrite`），超时 180 秒，失败不走全局错误提示
- [x] 2. `utils/stepBubbles.ts`：优化结果 ↔ 气泡 ↔ 一步一行文本的纯函数
- [x] 3. `components/common/StepBubbles.vue`：气泡列表（参数高亮、改文本 / 上下移 / 删除 / 新增）
- [x] 4. `utils/loginAccount.ts`：登录账户哨兵值与判断函数
- [x] 5. `views/create/index.vue` 整文件重写：单栏表单、目录下拉末尾新增目录、登录账户并入执行环境并跟随默认账户、内联新建登录账号
- [x] 6. AI 优化（`full`）→ 步骤气泡 + 已参数化 / 建议确认 / 提示 / 待确认；撤销优化
- [x] 7. 创建（`rewrite`）→ 确认弹窗（可编辑气泡）→ 确认后落库；账户 / 目标网址校验前移
- [x] 8. `api/cases.ts` / `stores/cases.ts` / `types/index.ts`：创建参数与 `Environment` 类型补字段
- [x] 9. `components/layout/MainLayout.vue`：登录态就绪后加载项目列表（修复直接刷新页面项目列表为空）

## 测试

- [x] 10. 单测（red → green）：`utils/stepBubbles.test.ts` 13 例、`utils/loginAccount.test.ts` 5 例
- [x] 11. `vue-tsc --noEmit` 通过，改动文件 `read_lints` 零错误
- [x] 12. 前端全量单测 12 文件 144 例通过
- [x] 13. 端到端（真实后端 + 真实模型）：环境默认账户带出与切换、内联新建登录账号、新增目录、AI 优化参数化、气泡编辑、创建确认、免登录创建、替换预览
- [x] 14. 创建页 6 档分辨率截图，无横向溢出
- [ ] 15. 新建用例在引擎上的执行冒烟（本次因执行引擎模型免费额度用尽未跑通，见 verification/report.md）
