# 验收用例清单：step-context-config

## 一、自动化单测（已完成）

| 编号 | 用例 / 覆盖点 | 代码位置 | 结果 |
|---|---|---|---|
| B1 | `StepContexts.normalize` trim/去空/数字键排序；非法 JSON、非对象、非字符串、非法键、越界键、单步 >2000、整体 >20000 抛异常 | `backend/platform-service/src/test/java/com/smarttesting/platform/util/StepContextsTest.java` | 通过 |
| B2 | `StepContexts.toJson` 规范排序与转义；`countNonEmptyLines` 兼容空白行/CRLF | 同上 | 通过 |
| B3 | `StepContexts.migrate` 同行保留、等长替换沿用、插入后移、删除/拆分丢弃、多区间混合；`valuesLenient`/`parseLenient` 容忍脏数据 | 同上 | 通过 |
| B4 | 标准化：带 context 行原样保护、其余块拆句后 context 索引后移；无 context 退化旧行为；全部受保护不调模型 | `service/NlpStandardizationStepContextsTest.java` | 通过 |
| B5 | YAML 生成提示词：无 context 原样；有 context 追加规则与 1-based 行号补充且不改写原 nlp | `service/YamlGeneratorStepContextTest.java` | 通过 |
| B6 | 控制器：创建带上下文校验/标准化重排/非法 400；更新整体替换、`{}` 清空、只改 nlp 按行迁移并置 STALE、只改上下文不置 STALE、非法 400 不落库 | `controller/TestCaseControllerStepContextsTest.java` | 通过 |
| E1 | 引擎：`normalizeStepContexts` / `contextOf` / `buildAiActOptions`（动态+context 组合）；`renderTaskInput` 渲染 stepContexts 占位符；`executeAsyncSchema` 接受 stepContexts；`toQueueTask` 透传（HTTP 与作业共用） | `execute-service/tests/step-contexts.test.ts` | 通过 |
| F1 | 前端：`parseStepContexts`/`serializeStepContexts` 往返与容错；`contextsFromSteps`/`applyContextsToSteps` 空步骤忽略；`reconcileContextsByLines` 与后端同规则；`attachContextsBySourceIndex`（拆分复制、无 sourceIndex 兜底、`resultToSteps` 保留 sourceIndex）；`stepsFromText` 上下文迁移；长度校验 | `frontend/src/utils/stepContexts.test.ts` | 通过 |
| F2 | 前端既有 `stepBubbles` / `caseStepsStorage` 回归 | `frontend/src/utils/stepBubbles.test.ts`、`caseStepsStorage.test.ts` | 通过 |

## 二、构建与静态检查（已完成）

| 编号 | 检查 | 结果 |
|---|---|---|
| V1 | 后端 `mvn -q -pl platform-service -am compile -DskipTests` | exit 0 |
| V2 | 后端 `mvn -q -pl platform-service -am test`（全量） | 515 tests / 0 failures / 0 errors（67 个测试类） |
| V3 | 引擎 `npx tsc --noEmit` 与 `npm run build` | exit 0 |
| V4 | 引擎 `npx vitest run` | 182 passed；4 个失败均为既有 `tests/logger.test.ts`（logger.ts 未改动、未导出 DailyLogStream/pruneOldLogs，与本次无关） |
| V5 | 前端 `npm run build`（含 `vue-tsc --noEmit`） | exit 0 |
| V6 | 前端 `npx vitest run`（全量） | 311 passed / 30 files |
| V7 | 前端改动文件 `ReadLints` | 无诊断 |

## 三、部署后待实测（当前未验证）

| 编号 | 场景 | 步骤 / 预期 | 状态 |
|---|---|---|---|
| A1 | 迁移生效 | 启动新版 platform-service，Flyway 自动执行 `V20261221__add_case_step_contexts.sql`，`test_cases` 出现 `step_contexts` 列 | 待部署 |
| A2 | 创建/更新接口 | `POST /api/platform/cases` 带 `stepContexts` 返回保存值；越界/超限返回 400；`PUT` 传 `{}` 清空、只改 nlp 自动迁移；仅改上下文不把 RECORDED 脚本置 STALE | 待部署 |
| A3 | NLP 模式执行 context 生效 | 用例某步配置上下文并执行，引擎日志/报告（Midscene task）中该步 `aiAct` 携带 context，且 prompt 缓存键变化 | 待部署 |
| A4 | YAML 模式生成与执行 | 详情页带上下文重新生成 YAML，对应 flow item 出现 `context`；执行时 YAML 透传生效 | 待部署 |
| A5 | 缓存与录制语义 | 修改上下文后不触发缓存清空/脚本 STALE；执行一次后上下文步骤缓存按新键写入 | 待部署 |
| A6 | 前端交互冒烟 | 创建页「步骤气泡 / 上下文」展开、添加/编辑/删除步骤保留上下文、字数校验、保存后详情页回显 | 待部署 |
