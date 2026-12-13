# Proposal: ai-optimize-adoption

## 为什么改

用户诉求（原话要点）：

1. 在创建测试里输入后，点「AI 优化」（本页变成气泡）或点「创建」后，**用例管理 - 详情里也是气泡形式**；详情里可以更新气泡，再点优化，**依据是用户修改后的内容**
2. 统计一个 **AI 优化采纳率**，位置要显眼
3. **左侧栏分组可展开 / 收起**（如工作台可展开可收起），默认只显示工作台，汇总（分组标题）字大一点

现状：详情页描述只有文本编辑器，AI 优化在弹窗里出气泡、应用后写回纯文本；AI 优化没有任何效果度量；侧边栏分组标题是纯文本，不可收起。

## 改什么

### 1. 详情页步骤气泡

- 用例描述默认以步骤气泡展示（一步一行一个气泡），支持改 / 增 / 删 / 排序，可一键切回文本编辑
- 气泡与文本双向同步：气泡改动即文本改动（保存流程不变）
- 「AI 优化」的输入始终是当前气泡合成的文本 —— 用户先改气泡再优化，就是按修改后的内容优化
- 优化弹窗点「应用」后，详情页直接展示带操作类型（aiTap / aiInput / formFill…）的气泡
- 已落库用例的操作类型没有存储：同一浏览会话内（创建页 → 详情、详情应用后）按会话记录恢复；其它情况气泡不显示操作类型标签

### 2. AI 优化采纳率

口径（假设，已实现为可调整的后端逻辑）：

- **步骤采纳率**（主数字）：已应用的优化结果里，**原样保留**（未修改、未删除）的 AI 步骤 ÷ AI 产出步骤。用户改过的、删掉的步骤不算采纳；用户新增的步骤不计入
- **应用率**（副指标）：应用次数 ÷ 优化次数。弹窗关闭未应用、撤销优化、被新结果替换算未应用
- 统计范围：近 30 天全部用户

落地：

- 新表 `nlp_optimize_record`（迁移 `V20261205__add_nlp_optimize_record.sql`）：优化成功返回即登记，前端在应用 / 放弃后上报；采纳步骤数由**后端**拿最终文本与优化结果逐行比对得出，前端只上报最终文本
- 接口：`POST /api/platform/nlp/{optimizeId}/adoption`（apply / discard，幂等）、`GET /api/platform/nlp/stats?days=30`
- 展示位置：**首页看板最上方的通栏卡片**（主数字 + 应用率 + AI 产出 / 采纳步骤数 + 今日优化 + 近 7 日柱状），问号图标解释口径

### 3. 侧边栏分组

- 五个分组（工作台 / 测试资产 / 结果与分析 / 工具 / 设置）标题可点击展开 / 收起，带箭头
- 默认只展开工作台；用户的选择记在本地存储
- 侧边栏整体收起（只剩图标）时所有菜单项照常显示；进入已收起分组里的页面时自动展开该分组
- 分组标题 12px → 14px 加粗

## 影响范围

- 后端：`entity/NlpOptimizeRecord`、`mapper/NlpOptimizeRecordMapper`、`model/NlpOptimizeAdoptionRequest`、`model/NlpOptimizeStats`、`service/NlpOptimizeStatsService`、`controller/NlpOptimizeController`（optimize 返回 `optimizeId`；新增 2 个接口）、`model/NlpOptimizeRequest.source`、SQL 迁移
- 前端：`views/detail/index.vue`、`views/create/index.vue`、`views/home/index.vue`、`components/layout/MainLayout.vue`、`components/common/NlpOptimizeDialog.vue`、`components/common/StepBubbles.vue`、`utils/caseStepsStorage.ts`（新增）、`utils/sidebarGroups.ts`（新增）、`utils/stepBubbles.ts`、`api/nlp.ts`
- 执行引擎、插件：无改动

## 不做什么

- 不把操作类型落到 `test_cases`（需要加列；本期用会话记录覆盖"创建后立刻进详情"的主路径）
- 采纳率不做按用户 / 按项目拆分，不做导出
