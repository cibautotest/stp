# Tasks: nlp-optimize-service

## 后端

- [x] 1. `NlpOptimizeService`：拆行 → 透传判定 → 模型改写 → 按原始行组装与占位符校验 → 参数化（full）→ 派生字段
- [x] 2. `NlpOptimizeController`：`POST /api/platform/nlp/optimize`，400 / 503 映射
- [x] 3. `NlpOptimizeRequest` / `NlpOptimizeResult`（含 `Step` / `Segment`）
- [x] 4. `ParameterizationAiClient.complete` 增加带超时参数的重载，NLP 优化使用 120s
- [x] 5. `TestCase.nlpOptimized` 请求侧标记 + `TestCaseController.create` 跳过二次标准化
- [x] 6. 编译 `mvn -q -pl platform-service -am compile -DskipTests` 通过

## 测试

- [x] 7. 单测（red→green）：`NlpOptimizeServiceTest` 18 例
- [x] 8. 单测：`NlpOptimizeControllerTest` 4 例
- [x] 9. 单测（red→green）：`TestCaseControllerCreateTest` 2 例
- [x] 10. 后端全量回归 229 例 0 失败
- [x] 11. API 实测：`verification/api-verify.ps1` 25 步全过（真实模型）

## 前端（后续变更承接）

- [x] 12. 步骤气泡组件：序号 / API 类型标签 / 指令 / 参数高亮 / 待确认状态，支持编辑、删除、排序（`create-page-simplify`）
- [x] 13. 创建页：「AI 优化」(full) 与「创建」(rewrite) 接入统一接口；创建时带 `nlpOptimized=true`（`create-page-simplify`）
- [x] 14. 详情页：「AI 参数化」改名「AI 优化」并接入统一接口（full）（`case-detail-run-log`）
- [ ] 15. 三入口一致性的端到端验收（P8）

## 补充（2026-12-05）

- [x] 16. `full` 模式的推测参数化：默认应用最可能的结果并标待确认，返回按可能性排序的候选；前端点击可切换或自定义（`optimize-parameter-candidates`，修改了本变更 D3"只自动应用精确匹配"的决定）
