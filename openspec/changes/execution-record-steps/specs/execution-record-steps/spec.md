# Spec: execution-record-steps

## 能力：报告步骤执行记录

### ADDED

#### 场景 1：执行开始时生成步骤清单

- Given 平台已为该次执行预创建报告（`reportId`）
- When 执行引擎开始执行（NLP/YAML/CODE 任一模式）
- Then 引擎一次性上报步骤计划；平台落库为 `pending`，步骤包含 `index/label/phase`
- And 登录方式非 `none` 时，登录步骤排在业务步骤前并标记 `phase=login`
- And 步骤粒度：NLP 每行一步；YAML 每个 `tasks[].name` 一步；CODE 每个动作代码行一步

#### 场景 2：步骤结束上报状态与截图

- Given 步骤计划已存在且报告未到终态
- When 引擎完成某一步（成功或失败）
- Then 引擎截图（JPEG）并同步上报该步状态、耗时、错误文案与截图
- And 平台保存截图文件并更新步骤；`status=error` 表示断言失败或异常失败
- And 读取步骤列表时，非终态报告的第一条 `pending` 步骤呈现为 `running`，其余仍为 `pending`

#### 场景 3：读取步骤与截图

- Given 用户有该报告所属项目的访问权限
- When 请求 `GET /api/platform/reports/{id}/steps`
- Then 返回报告状态与步骤列表（含状态、耗时、错误、截图 URL）
- When 请求步骤截图地址
- Then 返回对应 JPEG；无权限返回 403，无截图返回 404

#### 场景 4：取消执行

- Given 报告处于非终态且关联执行任务存在
- When 用户（有权限）调用 `POST /api/platform/reports/{id}/cancel`
- Then 平台节点作业走 `ExecutionJobStateService.cancel`；本地执行机转发引擎 `/execute/{executionId}/cancel`
- And 报告置 `cancel`，当前未完成步骤置 `error`（用户已取消），后续步骤保持 `pending`
- And 引擎尽快关闭浏览器打断当前步骤并在终态上报 `cancelled`

#### 场景 5：最近报告与执行中状态恢复

- Given 用例触发单条执行 / 创建即执行 / 批量执行（含定时批量）
- When 平台为该用例预创建报告
- Then 写入 `test_cases.last_report_id`（测试计划内报告不写）
- And 用例详情/列表接口返回 `lastReportId` 与 `lastReportStatus`
- When 用户重新打开用例详情
- Then 若最近报告状态非终态，执行按钮显示为「执行中」，并展示「停止」与「查看测试记录」

#### 场景 6：前端执行记录展示

- Given 报告处于非终态
- When 打开执行记录面板
- Then 每 1 秒轮询一次步骤接口，报告进入终态后再拉取一次并停止轮询
- And 左侧展示步骤及状态、登录阶段默认折叠、自动滚动到当前步
- And 右侧展示截图：默认跟随最新已完成步骤；点击已完成步骤锁定并显示「回到实时」；未完成步骤不可点击；失败报告默认选中第一个 error 步骤
- And 点击执行提交成功后自动打开一次执行记录抽屉，关闭后不重复自动弹出

#### 场景 7：用例列表与报告入口

- When 用户在用例列表页
- Then 不展示「执行」与「停止」按钮；存在 `last_report_id` 时展示「查看测试记录」并打开同款抽屉
- And 报告详情单条报告（非 BATCH）展示「执行记录」页签；计划报告用例报告行展示「查看记录」
- And 历史报告无步骤数据时显示空状态提示
