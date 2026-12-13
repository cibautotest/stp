-- 变量引用索引：每行存该用例文本里出现过的 ${路径}（去重、\n 分隔），保存用例时重算。
-- 变量引用只与叶子路径有关、与环境无关（SIT / UAT 中同名路径共享同一份引用统计）。
ALTER TABLE `test_cases`
  ADD COLUMN `variable_refs` TEXT COMMENT 'Referenced variable paths (newline separated, recomputed on save)' AFTER `url`;
