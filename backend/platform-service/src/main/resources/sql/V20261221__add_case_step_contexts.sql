-- 用例步骤补充上下文：JSON 稀疏对象 {"<nlp 非空行 0-based 序号>": "<context>"}，不进入 nlp 业务描述
ALTER TABLE `test_cases`
  ADD COLUMN `step_contexts` LONGTEXT NULL COMMENT '步骤级补充上下文 JSON 稀疏对象（键为 nlp 非空行 0-based 序号，值为 context 文本）' AFTER `nlp`;
