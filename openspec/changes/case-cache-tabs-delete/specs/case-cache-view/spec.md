# 用例缓存查看与删除

## ADDED Requirements

### Requirement: 缓存按基础缓存与环境分片分页签展示
用例详情页「查看缓存」弹窗 SHALL 将 `test_cases.cache_content`（基础缓存）与 `case_caches` 分片（`base` / `env_{环境ID}`）拆分为独立页签，不再纵向堆叠；环境分片使用环境名称作为页签标题，查找不到环境时回退 `cacheKey`；打开弹窗时优先定位当前用例所选环境对应页签。

#### Scenario: 多个环境分片
- WHEN 用例存在基础缓存与 `env_e1`、`env_e2` 分片
- THEN 弹窗展示「基础缓存」+ 各环境名称页签，每个页签仅显示自身内容。

### Requirement: 缓存内容按节点折叠展开
缓存内容展示 SHALL 采用类似 JSON Viewer 的语法高亮代码文本形式（带行号），并在文本行上提供折叠/展开控件：按缩进识别父子节点，点击行首箭头原地收起/展开该节点的子行，折叠行展示节点摘要（prompt）与折叠行数；`- type:` 缓存节点默认折叠，支持全部展开/收起。

### Requirement: plan 内 locate 引用关联 locate 缓存数据
缓存内容中的 `locate: xxx` 行 SHALL 与顶层 `type: locate` 节点按 `prompt` 精确匹配；匹配行的行尾展示小眼睛按钮，点击弹出小框展示整个 locate 节点数据（`type`、`prompt`、`cache` 及全部字段，不只是单个 xpath）；未匹配时在弹框中提示未找到对应节点。

#### Scenario: plan 的 flow 引用了 locate 节点
- WHEN plan 的 `yamlWorkflow` 中出现 `locate: 测试指令（NLP）输入框`，且存在 `type: locate`、`prompt: 测试指令（NLP）输入框` 的节点
- THEN 该 `locate:` 行尾出现小眼睛，点击后展示该 locate 节点的完整内容。

### Requirement: 删除缓存
用户 SHALL 能在缓存弹窗中删除单个页签对应缓存（基础缓存或单个环境分片）以及删除全部缓存（基础缓存 + 所有分片），删除前须二次确认；删除全部后关闭弹窗；删除单个后刷新剩余缓存页签，若已无缓存则关闭弹窗。
