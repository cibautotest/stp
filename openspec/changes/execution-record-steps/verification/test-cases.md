# 验证用例清单（执行记录）

> 说明：按用户要求，本次仅完成构建打包与单元测试；以下端到端/联调用例由用户自行执行，未由编码助手实测。

## 一、构建与单测（已执行）

1. [x] 执行引擎 `npx tsc --noEmit` 类型检查通过
2. [x] 执行引擎 `npm run build` 构建通过（`dist/` 产出）
3. [x] 执行引擎新增单测 `test/step-execution.test.ts`：9 项通过（步骤计划 NLP/YAML/CODE/登录、行号解析、上报协议/重试、截图耗时）
4. [x] 执行引擎源码单测（排除历史失败 `tests/logger.test.ts`）：21 文件 / 174 项通过
5. [x] 执行引擎既有 `test/worker-placeholder.test.ts` 6 项通过（兼容取消管理器 mock）
6. [x] 后端 `mvn -q -pl platform-service -am compile -DskipTests` 编译通过
7. [x] 后端 `mvn -q -pl platform-service -am package -DskipTests` 打包通过并产出 jar
8. [x] 后端 `ReportStepServiceTest` 4 项、`ReportCancelServiceTest` 4 项、`TestCaseLastReportServiceTest` 1 项通过
9. [x] 后端相关回归：`ExecutionDispatcherTest` 17 项、`ExecutionReportServiceTest` 5 项、`CaseExecutionServiceTest` 19 项通过
10. [x] 前端 `npm run type-check`（vue-tsc --noEmit）通过
11. [x] 前端 `npm test`：29 文件 / 297 项通过（含新增 `src/utils/executionSteps.test.ts` 4 项）
12. [x] 前端 Vite 构建：`npx vite build --emptyOutDir false` 通过并产出 `dist/`

## 二、端到端实测（由用户执行）

1. [ ] NLP 用例执行：执行记录抽屉自动打开一次；左侧业务步骤逐行出现，状态 pending→running→success/error；右侧默认跟随最新完成步骤截图
2. [ ] 登录阶段：带登录方式执行时，步骤列表前置「登录阶段」并默认折叠，展开可查看各登录步骤状态与截图
3. [ ] YAML 用例：步骤为 `tasks[].name`；每任务结束截图可见；原生报告内容仍完整
4. [ ] CODE 用例：步骤为动作代码行；循环执行同一行时状态/截图被最后一次覆盖
5. [ ] 报告详情「执行记录」页签：运行中每秒刷新、完成后停止轮询；失败报告默认选中首个 error 步骤；点击已完成步骤锁定查看并可「回到实时」
6. [ ] 历史报告（无步骤数据）显示空状态提示；批量合并报告不显示执行记录页签
7. [ ] 用例列表：无「执行」「停止」按钮；有最近报告的用例显示「查看测试记录」抽屉
8. [ ] 用例详情：执行中离开再进入仍显示「执行中」+「停止」；停止后按钮恢复且当前步骤显示「用户已取消」
9. [ ] 停止范围：本地执行机停止（引擎关闭浏览器打断当前步骤）与平台节点停止（心跳下发杀容器）
10. [ ] 批量执行中从用例详情停止：确认框提示会结束整个批量任务，停止后整批取消
11. [ ] 测试计划报告：用例报告行「查看记录」可看步骤；计划报告列表/详情概览「停止执行」可取消计划
12. [ ] 创建即执行 / 定时批量执行写入 `last_report_id`；测试计划执行不写
13. [ ] 报告删除后 `report_step` 记录与 `./data/report-steps/{reportId}/` 截图目录同步清理
14. [ ] 无权限用户访问步骤/截图/停止接口返回 403
