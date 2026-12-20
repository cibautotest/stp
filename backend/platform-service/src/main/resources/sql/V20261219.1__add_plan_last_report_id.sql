-- 测试计划记录最新计划报告ID，用于概览/列表关联最近一次执行结果
ALTER TABLE `test_plans`
  ADD COLUMN `last_report_id` bigint DEFAULT NULL COMMENT '最新计划报告ID (plan_reports.id)' AFTER `last_batch_id`,
  ADD KEY `idx_last_report_id` (`last_report_id`);

UPDATE `test_plans` p
SET p.`last_report_id` = (
  SELECT MAX(r.`id`) FROM `plan_reports` r WHERE r.`plan_id` = p.`id`
)
WHERE p.`last_report_id` IS NULL;
