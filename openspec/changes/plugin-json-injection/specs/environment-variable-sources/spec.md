# Spec Delta

## Purpose

执行环境的每个变量都能看出是怎么来的：手工添加、文件导入，或插件录制。

## ADDED Requirements

### Requirement: 变量来源标记

每个环境变量 SHALL 带有来源标记，取值为 `manual`（手工）、`import`（文件导入）或 `plugin`（插件录制）；来源只用于展示，SHALL NOT 影响取值与执行。环境编辑器 SHALL 在每个变量旁显示来源标签，悬浮可见说明。

#### Scenario: 手工添加的变量
- **WHEN** 用户在环境编辑器里添加变量并保存
- **THEN** 该变量的来源显示为「手工」

#### Scenario: 文件导入带入的变量
- **WHEN** 用户通过导入文件新增或改动了某些变量的取值并保存
- **THEN** 这些变量的来源显示为「导入」，未被导入触及的变量保留原来源

#### Scenario: 删除变量后
- **WHEN** 用户删除一个带来源标记的变量并保存
- **THEN** 该变量的来源记录随之清除，重新添加同名变量时按「手工」

#### Scenario: 旧数据
- **WHEN** 打开一个在引入来源标记之前创建的环境
- **THEN** 所有变量显示为「手工」，功能不受影响

### Requirement: 新增变量时记录来源

`POST /environments/{id}/variables` SHALL 接受可选的 `source` 参数（`manual` / `import` / `plugin`），缺省为 `manual`；取值不合法时按 `manual` 处理。

#### Scenario: 带来源新增变量
- **WHEN** 调用方以 `source: plugin` 新增变量
- **THEN** 该变量的来源为「插件录制」
