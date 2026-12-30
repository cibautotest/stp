# Spec: step-orchestration

## 能力：统一步骤编排（首期·核心垂直切片）

### ADDED

#### 场景 1：步骤列表为唯一真相源

- Given 测试人员在用例创建/详情页编排步骤
- When 保存用例
- Then 用例以 `steps` JSON 数组落库（每步含 id/type/name/params/description/cacheable/output）
- And 后端由步骤列表派生 `nlp`（每步一行）覆盖入参 nlp，供插件/搜索/旧消费方读取
- And `executionMode` 固定为 NLP，不新增模式值

#### 场景 2：类型化步骤与参数表单

- Given 步骤编排编辑器展示步骤卡片
- When 收缩步骤
- Then 卡片头部仅显示「类型徽章 + 步骤名称」（无名回退描述）
- When 展开步骤
- Then 头部顶端为名称输入框 + 类型选择器（类型徽章与选择器合一，单控件展示当前类型并可切换），body 为按类型参数表单
- And 行内操作（缓存/上移/下移/复制/删除）悬浮时显示，默认缓存不占视觉（仅突出「不缓存」）
- And 添加步骤通过二级菜单（分组→类型），菜单挂 body 级 portal 不被祖先 overflow 裁剪，菜单内部滚动不关闭

#### 场景 3：结构化意图类型编译为 aiAct

- Given 用户添加 select/datePicker/check 类型步骤
- When 下发执行
- Then 这些步骤的 opType 为 aiAct，intent 由参数渲染（Midscene 1.12.2 无专用下拉/日期/勾选方法）
- And datePicker 与提取类（query/boolean/number/string/ask/locate）默认 cacheable:false

#### 场景 4：引擎按 opType 分发

- Given 平台下发含 steps 数组的执行请求（executionMode=NLP）
- When 引擎执行
- Then 逐步骤按 opType 分发：默认 aiAct(intent)，精确动作→aiTap/aiInput 等，断言→aiAssert，等待→aiWaitFor，提取→aiQuery/aiBoolean/aiNumber/aiString/aiAsk，定位→aiLocate，sleep→精确等待，javascript→evaluateJavaScript，导航→page 原生，文件→引擎自定义步骤
- And 每步推 step_progress；cacheable:false 步不读写缓存
- And 登录阶段语义不变（独立缓存 login_{methodId}、generateReport:false、同 page 继续业务、cache-status 回调）

#### 场景 5：存量 NLP 兼容

- Given 存量用例无 steps（仅 nlp 文本）
- When 执行
- Then 引擎退回现有按行 aiAct 逐句执行，行为零回归
- And 存量 YAML 用例与登录阶段 YAML 旧轨保留可用

#### 场景 6：隐藏 YAML 相关 UI（保留录制/Playwright 展示/CODE 执行）

- Given 用例详情页
- When 渲染
- Then 隐藏脚本面板的 YAML 页签（ScriptPanel hide-yaml）、「根据描述重新生成脚本」入口与 AI 生成 YAML 弹窗、执行方式中的 YAML 选项（禁用）、替换预览中的 YAML 行
- And **保留** Playwright 录制脚本展示页签（含编辑/诊断/保存脚本）、CODE 执行方式（code-mode-available 按录制状态）、NLP 执行成功自动录制 Playwright 脚本链路（worker.recordAndUploadScript 不变）
- And 保留登录方式管理、用例变量、执行配置、缓存、执行记录、报告入口
- And 后端登录 YAML 与存量 YAML 执行路径不删除

#### 场景 7：内联执行预览

- Given 用例编排页
- When 点击「执行预览」
- Then 不跳页，默认收起全部步骤，在编排页内逐行展示「步骤行 ↔ 派生 NLP」对齐视图（白底黑字）
- And 1:1 步骤一行对齐，ref/group（后续阶段）多行与步骤行对齐

#### 场景 8：步骤变更触发录制脚本 STALE

- Given 用例已有录制脚本（scriptStatus=RECORDED）
- When 修改 steps 并保存
- Then 用例有效内容哈希计入 steps，录制脚本置 STALE
- And 执行机回写脚本时按 dispatched_content_hash 做竞态保护

## 能力：步骤组资产与运行时变量（后续阶段，占位）

### ADDED（Phase 2-4，首期不实现）

#### 场景 9：步骤组资产活引用（Phase 2）

- Given 项目级步骤组资产存在
- When 用例通过 ref 步引用
- Then 执行时编译期递归内联展开最新版（环检测+深度≤5），资产改动自动生效于引用用例（缓存自然失效、录制脚本 STALE）

#### 场景 10：运行时变量（Phase 3）

- Given 提取步产出结果
- When 后续步骤引用 ${runtime.*}
- Then 引擎执行期维护 runtime 作用域并动态解析（替代一次性渲染）

#### 场景 11：存量迁移（Phase 4）

- Given 存量 NLP 用例
- When 运行迁移工具
- Then 机械迁移为 opType=aiAct、intent=原行文本的步骤（缓存键不变、近乎无损）