# Proposal: js-form-batch-fill

## 为什么改

- 需求来源：`improvement/js_input_imp.md`（P7）。一个页面要连续填多个输入框 / 选多个下拉 / 勾多个复选框时，现在每个字段都要一条 `aiInput` / `aiTap`，逐条走大模型视觉定位，慢且容易定位错
- 需求硬约束：**禁止简单 DOM 赋值式自动化**（`querySelector` + `el.value = x`）。必须先识别再操作、唯一匹配才操作、受控组件状态同步、操作后按页面实际状态校验
- 已确认的范围（用户选择）：
  1. 执行位置：**先做执行引擎**，插件侧以后复用同一套任务定义
  2. 控件范围：文本输入 / textarea、原生 select、复选框 / 单选框都要；**自定义下拉框回退 Midscene**
  3. 任务来源：引擎任务 + 平台生成（NLP 优化提示词 + 步骤气泡）
  4. 匹配失败：**先填完所有唯一匹配的字段，再把待确认的内容一次性报告给用户**

## 改什么

1. **执行引擎新增结构化任务 `formFill`**（`execute-service/src/core/form-fill.ts`）：页内脚本只负责"给控件起名字"和"读状态"，动作全部走 Playwright 原生操作（`fill` / `selectOption` / `check` / `uncheck` / `click`），每个字段填完重新读页面状态校验
2. **两种执行模式都支持**：NLP 模式识别 `批量填写：…` 行；YAML 模式新增 `formFill:` 自定义步骤（与 `uploadFile` 等并列，按段拆分执行）
3. **匹配规则**：按 label / placeholder / aria-label / name / data-field / 表单项标签 / 表格行首文字起名；先"完全一致"再"唯一互相包含"；对上多个可见控件 → 有歧义不填；控件异步出现 / 选项异步加载时等待重试
4. **后端 NLP 优化产出 formFill**：提示词增加规则 11（规则 1"跨控件必须拆步"的例外）；`Step` 新增 `actions`（由程序从步骤文本解析，不依赖模型另给）；`批量填写：` 行不送 AI 直接透传
5. **前端气泡**：formFill 气泡显示"表单批量填写"标签和一行一个字段的字段行；落库文本仍是这一行步骤描述

## 影响范围

- 执行引擎：`core/form-fill.ts`（新增）、`core/yaml-runner.ts`（自定义步骤识别、NLP 行级识别、分段执行）
- 后端：`util/FormFillInstruction.java`（新增）、`model/NlpOptimizeResult.java`（`Step.actions`、`FormFillAction`）、`service/NlpOptimizeService.java`（方法白名单、提示词、透传、动作解析）、`service/YamlGeneratorService.java`（提示词）
- 前端：`api/nlp.ts`、`utils/stepBubbles.ts`、`components/common/StepBubbles.vue`
- 无数据库、插件改动

## 不做什么

- 不做任意 JavaScript 字符串注入（任务数据是结构化的，引擎不执行模型生成的代码）
- 不处理自定义下拉框（Element / AntD 等需要点开再选的）：由提示词要求保持为独立步骤，交给 Midscene
- 待确认字段不做自动回退到 Midscene：按用户选择，直接失败并列出已填 / 待确认清单
- 插件侧本期不接（后续复用 `formFill` 任务定义）
