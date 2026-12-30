-- 统一步骤编排：test_cases 新增 steps（唯一真相源 JSON 数组）
-- 每步含 id/type/name/params/description/cacheable/output；nlp 由 steps 派生。
-- 存量用例 steps 为 NULL，执行时退回按行 aiAct（兼容）。
ALTER TABLE test_cases ADD COLUMN steps LONGTEXT NULL COMMENT '统一步骤列表 JSON（唯一真相源）';