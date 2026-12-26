-- 用例更新人：记录最近一次修改用例的用户 ID（用于用例列表展示更新人）
ALTER TABLE `test_cases`
  ADD COLUMN `updated_by` BIGINT NULL COMMENT '更新人用户ID' AFTER `created_by`,
  ADD KEY `idx_updated_by` (`updated_by`);
