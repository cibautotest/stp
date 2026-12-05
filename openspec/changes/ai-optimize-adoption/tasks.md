# Tasks: ai-optimize-adoption

## 后端：采纳率

- [x] 1. SQL 迁移 `V20261205__add_nlp_optimize_record.sql`（新表，无 BOM）；本地 MySQL 已执行
- [x] 2. `entity/NlpOptimizeRecord`、`mapper/NlpOptimizeRecordMapper`、`model/NlpOptimizeAdoptionRequest`、`model/NlpOptimizeStats`
- [x] 3. `service/NlpOptimizeStatsService`：`recordShown`（失败不影响优化）、`reportAdoption`（幂等）、`stats`、`countAdopted`
- [x] 4. `NlpOptimizeController`：optimize 返回 `optimizeId`；`POST /{optimizeId}/adoption`、`GET /stats`
- [x] 5. 单测 `NlpOptimizeStatsServiceTest` 7 例、`NlpOptimizeControllerTest` +2

## 前端：详情页气泡

- [x] 6. `utils/caseStepsStorage.ts`：`stepsFromText` / `saveCaseSteps` / `loadCaseSteps`；单测 7 例（红 → 绿）
- [x] 7. `utils/stepBubbles.ts`：`nlpToSteps` 支持 `unlabeled`；`StepBubbles.vue` 对空 `method` 不显示标签、新增步骤沿用
- [x] 8. `NlpOptimizeDialog.vue`：`apply` 事件带 `steps` / `optimizeId` / `candidates`；关闭未应用上报放弃
- [x] 9. `views/detail/index.vue`：默认气泡展示、与文本双向同步、切换文本 / 气泡、应用后带操作类型、按用户修改后的气泡内容再次优化

## 前端：采纳率

- [x] 10. `api/nlp.ts`：`reportOptimizeAdoption`、`getOptimizeStats`、`source`
- [x] 11. 创建页：创建成功上报 apply 并保存会话步骤；撤销 / 被新结果替换上报 discard
- [x] 12. 详情页：应用即上报 apply
- [x] 13. 首页看板顶部通栏卡片（主数字 / 应用率 / 步骤数 / 今日优化 / 近 7 日柱状 / 口径说明）

## 前端：侧边栏分组

- [x] 14. `utils/sidebarGroups.ts`：分组配置 + 纯函数；单测 7 例
- [x] 15. `MainLayout.vue`：分组标题可点击展开 / 收起，默认只展开工作台，本地记忆，标题 14px 加粗

## 验证

- [x] 16. 后端全量单测 273 例 0 失败
- [x] 17. 前端全量单测 207 例通过、`vue-tsc --noEmit` 通过、`read_lints` 零错误
- [x] 18. 接口实测（本地 platform + 真实模型）：optimize → adoption（apply / 幂等 / 400 参数 / 400 不存在 / 400 非法 action）→ stats
- [x] 19. 界面实测 19/19（首页卡片、侧边栏分组、详情气泡编辑 / 切换 / 再次优化 / 应用后带操作类型、首页统计随应用变化）

## P8 多代理复审与修复

- [x] 22. 后端：采纳上报改为条件更新（`status=shown` 才生效）+ 记录归属校验；分母只算 AI 产出步骤（`Step.aiProduced`，透传 / 回退的原文行不算）；逐日天数 `min(7, 窗口)`；时间戳走 `FieldFill`；指令日志降为 debug；formFill 解析加保护
- [x] 23. 前端：会话步骤不再丢弃未标操作类型的行（否则一致性校验必失败）；应用优化 / 文本变更后保存会话步骤；创建确认防双击；分组标题改 `<li>`、支持空格键、本地存储异常保护；采纳率卡片换行与空柱占位；`parseFormFill` 取值含动作返回 null（三端一致）
- [x] 24. 接口回归（真实模型，本地 platform 重启两次加载修复）16 / 16 通过 + 查库核对字段；回归中发现并修复「status 被写成动作名 apply」；脚本存为 `verification/adoption-api-check.cjs`
- [x] 25. 界面回归 11 / 11（分组 `<li>` / 点击 / 空格 / 回车 / 刷新记忆、首页卡片 1440 与 1100 宽、详情气泡），脚本存为 `verification/adoption-ui-check.cjs`；创建 → 详情气泡带操作类型链路、侧边栏图标栏已实测
- [ ] 26. 执行引擎真实模型成功链路（E21）：引擎自身模型账号返回 403 Free quota exhausted，属环境限制，未取得证据
- [ ] 27. 服务器部署：MySQL 执行迁移（先去 BOM）+ platform jar + 前端 dist
- [ ] 28. 长期观察：采纳率口径是否需要调整（如改为"保存时"而非"应用时"），是否需要按用户 / 项目拆分
