# Design: js-form-batch-fill

## 1. 任务定义（三端同一套语法）

步骤描述（落库文本，NLP 模式按它识别）：

```
批量填写：输入[姓名]=张三；选择[用户类型]=企业用户；勾选[协议]；取消勾选[通知]；单选[性别]=男
```

YAML（YAML 模式自定义步骤）：

```yaml
- formFill:
    - { type: input, field: 姓名, value: 张三 }
    - { type: select, field: 用户类型, value: 企业用户 }
    - { type: check, field: 协议 }
```

解析器有三份实现，必须保持一致：引擎 `parseFormFillInstruction` / `parseFormFillItem`、后端 `FormFillInstruction`、前端 `parseFormFill`。

**为什么落库用一行文本而不是 JSON**：用例的 `nlp` 字段一直是"一步一行"的纯文本，气泡编辑、参数化、`${占位符}` 扫描都基于文本；formFill 这一行照样是"一步一行"里的一行，这些机制不用改。结构化 `actions` 由程序从文本解析（后端 `Step.actions`），模型只负责写这一行。

## 2. 引擎执行（`form-fill.ts`）

```
collectControls（页内脚本）→ 给每个控件起名字 + 标记 data-stp-ff + 可见/可用
   ↓
pickCandidate / pickRadio / pickOption（纯函数）→ 唯一匹配
   ↓
Playwright 原生操作：fill + blur / selectOption({index}) / check / uncheck / click(外层 label)
   ↓
readState（页内脚本）→ 重新读页面实际状态，逐字段校验
```

关键决策：

| 决策 | 理由 |
|---|---|
| 页内脚本只识别和读状态，不改 value | 满足"禁止 DOM 赋值"约束；`fill` 走真实输入事件，React / Vue 受控组件状态能同步 |
| 页内函数经 `evaluateInPage` 注入 | dev 模式 tsx（esbuild keepNames）会往函数体注入 `__name`，直接 `page.evaluate` 在页面里 `ReferenceError`（见 `dump-collector.ts` 同类问题） |
| 先完全一致、再唯一互相包含 | "协议"能匹配"同意协议"；包含关系对上多个可见控件即歧义，不挑第一个 |
| 单选框分两级匹配 | 一个字段对应一组控件：先找唯一分组名（表单项标签 / name），再在组内按选项名找唯一一个 |
| 原生 select 自己匹配选项再 `selectOption({index})` | 统一"完全一致 → 唯一包含"的匹配口径；Playwright 按 label 匹配的口径不可控 |
| 组件库复选框 / 单选框点外层 label | Element 等把原生 input 缩成 0 尺寸，`check()` 会超时；已读状态，已是目标状态不再点击 |
| 找不到控件 / 选项时隔 1.5s 重试，最多 2 次 | 覆盖"控件异步渲染""选项异步加载"（需求场景五）；最坏多等 3 秒 |
| 待确认不自动回退 Midscene | 用户选择"填完所有唯一的后，给用户确认"；失败信息列出已填 N 个字段和逐条待确认项、原因、候选 |

待确认原因：`not_found` / `ambiguous` / `not_interactive` / `value_not_found` / `action_failed`，候选控件名 / 选项取页面原文展示。

## 3. 接入 `yaml-runner.ts`

- `isCustomStep(item)`：`uploadFile` / `downloadFile` / `assertFile` / `formFill` 统一识别，`runTasksWithCustomSteps` 按它分段
- YAML 模式：`executeYamlFileStep` 增加 `formFill` 分支；有待确认字段时抛错，错误信息即待确认清单
- NLP 模式：`tryFormFillLine` 在自定义文件步骤识别之前执行；命中则不调用 `agent.aiAct`（不消耗模型）
- 临时标记 `data-stp-ff` 在 `finally` 里清理

## 4. 后端 NLP 优化

- 规则 11 是规则 1 的例外：**单个原始步骤（一行）内**有两个及以上可批量处理的字段才合并；不跨行合并（否则 `sourceIndex` 对不上，会被"AI 未返回该步骤"回退成重复步骤）
- `formFill` 步骤的指令必须是合规的 `批量填写：` 语法，由程序校验
  - 严格格式不对时先走宽松解析 `FormFillInstruction.normalizeLenient`：漏方括号（`输入姓名=张三`）、中文逗号分隔、全角括号 / 等号都能还原出字段和取值，还原成功就由程序写成标准格式（实测模型第一次就返回了 `批量填写：输入姓名=张三；选择用户类型=企业用户；勾选协议`）
  - 还原不出字段和取值 → 回退原步骤并标 `manual_review`（不替模型猜字段）
- 已是 `批量填写：` 的行不送 AI（与文件步骤、动态步骤一样透传）；写得不合规 → 保留原文并提示格式
- `actions` 在 `fillDerivedFields` 里按**最终**指令解析，保证参数化 / 候选替换后 `actions` 与文本一致
- `YAML_SYSTEM_PROMPT` 增加"批量填写行原样转 `formFill` 动作"的规则

## 5. 前端气泡

- `parseFormFill` 只认 `批量填写：` 开头且每段合规的行；`nlpToSteps` / `resultToSteps` 据此把气泡标成 `formFill`（手工输入的 NLP 也一样）
- formFill 气泡：方法名旁加"表单批量填写"标签，下面一行一个字段（`输入 姓名` / `选择 用户类型` …）；值仍在步骤文本里，`${参数}` 照常高亮、可换候选
- 编辑后是不是 `批量填写：` 格式决定气泡类型；不合规时提示格式
