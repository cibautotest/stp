# case-detail-page Specification

## Purpose
TBD - created by archiving change case-detail-workbench. Update Purpose after archive.

## Requirements

### Requirement: 详情页信息架构

用例详情页 SHALL 采用固定左右两栏布局：左侧为测试描述输入区，右侧为脚本区；用例元信息 SHALL 收敛到顶部条，不得占用主内容列宽。

#### Scenario: 打开用例详情
- **WHEN** 用户从用例列表进入某条用例详情
- **THEN** 顶部条显示用例名称、所属项目、创建时间、最近执行状态与时间
- **AND** 左侧显示该用例的原始描述文本，右侧显示 YAML 或 Playwright 脚本
- **AND** 两栏高度撑满视口，仅栏内滚动

### Requirement: 最近执行报告入口

顶部条最近执行状态旁 SHALL 提供报告入口，仅当该用例存在报告时可点击。

#### Scenario: 查看最近执行报告
- **WHEN** 用户点击状态旁的眼睛按钮
- **THEN** 在新窗口打开该用例最近一次执行的报告
- **AND** 无用例报告时按钮为禁用态

### Requirement: 执行方式选择

页面 SHALL 提供三种执行方式：自然语言执行（NLP）、YAML 脚本执行（YAML）、代码脚本执行（CODE），并在保存时写入用例的 `executionMode`。

#### Scenario: 代码执行不可用
- **WHEN** 用例`scriptStatus` 不为 `RECORDED`
- **THEN** “代码脚本执行”选项禁用并给出原因说明
- **AND** 用户仍可选择自然语言执行或 YAML 脚本执行

#### Scenario: 按所选方式执行
- **WHEN** 用户选择执行方式并点击执行
- **THEN** 以该方式提交执行，按钮进入执行中态，顶部条显示执行中
- **AND** 执行完成后顶部条状态与最近执行时间自动更新

### Requirement: 脚本查看与编辑

右侧脚本区 SHALL 通过页签在 YAML 与 Playwright 脚本之间切换，同一时刻只展示其一。

#### Scenario: 切换页签
- **WHEN** 用户点击 YAML 页签
- **THEN** 仅展示原始 YAML 文本，Playwright 编辑器完全隐藏
- **AND** 切回 Playwright 页签时保留未保存的编辑内容与光标位置

#### Scenario: 编辑并保存 Playwright 脚本
- **WHEN** 用户修改 Playwright 脚本并点击保存
- **THEN** 脚本内容写回用例
- **AND** 编辑器标题区的未保存标记消失

### Requirement: 脚本诊断

Playwright 编辑器 SHALL 对语法错误与运行时注入符号给出诊断，并在问题面板中列出、可定位到对应行。

#### Scenario: 使用未声明的 stp
- **WHEN** 脚本中出现 `stp.` 调用但本地无声明
- **THEN** 问题面板列出该行问题，说明 stp 由执行机运行时注入
- **AND** 点击问题条目可定位并选中对应行

#### Scenario: 语法错误
- **WHEN** 脚本存在括号不闭合等语法错误
- **THEN** 编辑器在对应位置标出错误，问题面板同步展示

### Requirement: 缓存查看

页面 SHALL 提供查看用例 Midscene 缓存的入口，展示缓存文件信息与内容。

#### Scenario: 无缓存
- **WHEN** 用例尚无缓存内容
- **THEN** 提示暂无缓存文件，不弹出空内容窗口
