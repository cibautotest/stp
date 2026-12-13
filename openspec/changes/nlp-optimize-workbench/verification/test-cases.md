# 验收用例：nlp-optimize-workbench

## A. 后端单元测试（`backend/platform-service/src/test/java/com/smarttesting/platform/service/NlpOptimizeStreamingTest.java`）

| # | 用例 | 输入 | 预期 | 覆盖点 |
|---|---|---|---|---|
| A1 | 事件顺序 | nlp 1 行、env 含变量、AI 流式返回 | 事件名依次 `stage, stage, reasoning, steps, stage, parameterize` | 阶段编排（`optimizeStreaming`） |
| A2 | 不自动参数化 | 同上，取值 `admin01` | `result.nlp` 与输入一致、`appliedParameters` 空、`parameterizationService.apply` 从未调用 | 右栏保持原值（红线） |
| A3 | 候选扫描优化后文本 | 输入 1 行、模型拆成 2 步 | `localPropose` 最后一次入参是「优化后一步一行」文本 | 行号错位的修复 |
| A4 | AI 失败 | `aiClient.stream` 抛异常 | 抛 `IllegalStateException("AI 优化失败…")` | 不把未优化内容当成功 |
| A5 | `localPropose` 本地匹配 | `在账号框输入 admin01` | 1 条候选，text=`admin01`，variable=`客户.账号` | 毫秒级候选（不调模型） |
| A6 | 同步 `full` 语义不变 | 精确匹配 | `nlp` 变成 `${客户.账号}`、`appliedParameters` 含变量 | API 兼容 / 采纳统计 |
| A7 | 单行输入 + 编号异常 | 1 行输入，模型返回 `sourceIndex` = 1/2/3 | 3 步，全部 `optimized`，不回退原文 | 长段落拆分容错 |
| A8 | 单行输入 + 空指令 | 1 行输入，模型返回 [有效, 空] | 只保留 1 条有效步骤 | 空指令不连坐 |
| A9 | 多行输入 + 编号越界 | 2 行输入，模型返回 `sourceIndex` = 1/9 | 第 1 行按模型改写、第 2 行回退原文并 `manual_review` | 多行不做乱映射 |

## B. 前端单元测试

### `frontend/src/utils/optimizeReplacement.test.ts`（10 条）

| # | 用例 | 预期 |
|---|---|---|
| B1 | 无生效项 | 原样返回基线 |
| B2 | 单项生效 | 只替换该取值，其它文本不动 |
| B3 | 多行基线 | 所有出现处一起替换（按值聚合） |
| B4 | 值长度降序 | `6222` 与 `6222021234` 同时生效时先替换长值，结果 `手机号 ${客户.手机号}` |
| B5 | 已是占位符 | 不重复替换 |
| B6 | 字母数字边界 | `admin01` 不命中 `admin012` |
| B7 | 单项撤销 | 移除后重算，另一项仍生效 |
| B8 | 撤销上一步 / 全部撤销 | pop 末项、清空后回到基线 |
| B9 | 同值换绑 | 只保留一条生效项 |
| B10 | 出现处统计 | 排除占位符区域与边界内的伪命中 |

### `frontend/src/utils/sseStream.test.ts`（5 条）

| # | 用例 | 预期 |
|---|---|---|
| B11 | `event:` + `data:` | `{name, data}` 正确 |
| B12 | 无 event | 默认 `message` |
| B13 | 多行 data | 换行拼接 |
| B14 | 心跳注释 | 返回 null，不产生事件 |
| B15 | data 内含冒号 | 不被截断 |

## C. API 实测（PowerShell + curl，直连新构建的 platform-service :8091）

| # | 接口 | 输入 | 预期 |
|---|---|---|---|
| C1 | `POST /api/platform/nlp/optimize/stream` | 4 行 NLP，env `SIT`（含 `测试主贷甲`、`00000000001`） | `started → stage(exact) → stage(rewrite) → reasoning* → steps → stage(parameterize) → parameterize → complete` |
| C2 | 同上 | 同 C1 | `steps` 里的取值是原文（无 `${…}`），`appliedParameters` 为空 |
| C3 | 同上 | 同 C1 | `parameterize.items` = 2 条精确候选（`贷款[0].主贷人.姓名` / `贷款[0].主贷人.手机号码`），`complete.optimizeId` 非空 |
| C4 | `POST /api/platform/parameterize/propose/local` | 1 行 NLP + env | 200，返回精确候选，未走模型（毫秒级） |
| C5 | 同上（错误环境） | deleted=1 的环境 id | `event:error` + `环境不存在或不属于该项目`（流式错误通道可用） |
| C6 | `POST /nlp/optimize/stream` | 单行长段落（8 个动作、含 3 个可匹配取值） | 拆出 **6 步**：3 个输入合并成 `formFill`、点击/等待/断言各一步，全部 `optimized`，`sourceIndex` 均为 1 |

## D. 前端交互（未做浏览器端到端验证）

| # | 用例 | 预期 | 状态 |
|---|---|---|---|
| D1 | 打开工作台 | 左栏阶段进度自动推进、reasoning 实时追加 | 未跑（见 report.md 的未验证项） |
| D2 | 中栏点开关 | 右栏立即出现 `${变量}` | 未跑（逻辑由 B1-B10 覆盖） |
| D3 | 撤销上一步 / 全部撤销 | 右栏回退到基线与模型原始输出 | 未跑（逻辑由 B7-B8 覆盖） |
| D4 | 应用 | 创建页描述草稿更新、气泡出现；详情页描述更新并提示保存 | 未跑 |
| D5 | 未应用直接关闭 | 二次确认 + 上报 discard | 未跑 |
