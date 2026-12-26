-- 用例创建人：记录创建用例的用户 ID（用于用例列表展示创建人）
ALTER TABLE `test_cases`
  ADD COLUMN `created_by` BIGINT NULL COMMENT '创建人用户ID' AFTER `script_recorded_at`,
  ADD KEY `idx_created_by` (`created_by`);
