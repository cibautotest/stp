## ADDED Requirements

### Requirement: 全景变量选择器支持 JSON 视图

“展示全部变量…”弹窗 SHALL 提供 列表 / JSON 两种视图，默认列表视图；JSON 视图以带缩进和语法着色的 JSON 行展示当前完整变量树，并支持折叠与叶子引用。

#### Scenario: 默认列表视图
- **WHEN** 用户从 `${` 联想列表点击“展示全部变量…”打开弹窗
- **THEN** 弹窗 SHALL 以列表视图展示，搜索框可用、点击叶子插入变量

#### Scenario: 切换到 JSON 视图
- **WHEN** 用户点击“JSON”切换按钮
- **THEN** 弹窗 SHALL 展示当前变量树的 JSON 结构（带来源时为 `case` / `env` 分组），对象与数组节点前显示折叠箭头

#### Scenario: JSON 视图点击叶子直接引用
- **WHEN** 用户点击 JSON 视图中的叶子节点行
- **THEN** 系统 SHALL 以该叶子完整路径（带来源时为 `case.路径` / `env.路径`）触发引用并关闭弹窗

#### Scenario: JSON 视图折叠与展开
- **WHEN** 用户点击对象 / 数组节点行
- **THEN** 该节点 SHALL 在展开与折叠间切换；折叠时隐藏子节点与闭合括号并显示 `{ … }` / `[ … ]`
- **WHEN** 用户点击“展开全部”或“折叠全部”
- **THEN** 所有容器节点 SHALL 分别展开或折叠

#### Scenario: 重新打开重置视图
- **WHEN** 关闭弹窗后再次打开
- **THEN** 视图 SHALL 恢复为列表视图，搜索关键字与折叠状态清空
