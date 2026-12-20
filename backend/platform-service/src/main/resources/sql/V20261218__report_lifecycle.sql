-- 报告生命周期重构：用例报告细分字段 + 测试计划报告表
-- 1) reports 扩展：执行人 / 执行方式 / 环境快照 / 起止时间 / 所属计划报告
ALTER TABLE `reports`
  ADD COLUMN `user_id` bigint DEFAULT NULL COMMENT '执行人用户ID（定时任务取任务负责人）' AFTER `project_id`,
  ADD COLUMN `trigger_type` varchar(16) DEFAULT NULL COMMENT '执行方式: manual/scheduled' AFTER `user_id`,
  ADD COLUMN `environment_id` varchar(64) DEFAULT NULL COMMENT '执行环境ID快照' AFTER `trigger_type`,
  ADD COLUMN `started_at` datetime DEFAULT NULL COMMENT '开始执行时间（执行端 started 回调时间）' AFTER `environment_id`,
  ADD COLUMN `finished_at` datetime DEFAULT NULL COMMENT '结束时间' AFTER `started_at`,
  ADD COLUMN `plan_report_id` bigint DEFAULT NULL COMMENT '所属测试计划报告ID（计划内用例报告）' AFTER `finished_at`,
  ADD KEY `idx_reports_user_id` (`user_id`),
  ADD KEY `idx_reports_trigger_type` (`trigger_type`),
  ADD KEY `idx_reports_environment_id` (`environment_id`),
  ADD KEY `idx_reports_plan_report_id` (`plan_report_id`);

-- 2) 历史报告状态映射为新枚举
UPDATE `reports` SET `status` = CASE LOWER(`status`)
  WHEN 'success' THEN 'success'
  WHEN 'passed' THEN 'success'
  WHEN 'failed' THEN 'error'
  WHEN 'error' THEN 'error'
  WHEN 'cancelled' THEN 'cancel'
  WHEN 'cancel' THEN 'cancel'
  WHEN 'pending' THEN 'pending'
  WHEN 'running' THEN 'running'
  ELSE LOWER(`status`)
END;

-- 3) 历史 BATCH 报告（批量/计划/定时任务混用）标记为 LEGACY_BATCH，不进入新的报告列表
UPDATE `reports` SET `type` = 'LEGACY_BATCH' WHERE `type` = 'BATCH';

-- 4) 历史报告可回填字段：执行环境 / 开始时间取自执行记录
UPDATE `reports` r
  JOIN `execution_record` er ON r.`execution_id` = er.`execution_id`
SET r.`environment_id` = COALESCE(r.`environment_id`, er.`environment_id`),
    r.`started_at` = COALESCE(r.`started_at`, er.`created_at`)
WHERE r.`execution_id` IS NOT NULL;

-- 历史报告完成时间按旧语义（落库即完成）回填为创建时间
UPDATE `reports`
SET `finished_at` = `created_at`
WHERE `finished_at` IS NULL AND `status` IN ('success', 'error', 'cancel');

-- 5) 历史报告执行人 / 执行方式：从执行作业回填（批次维度 / 作业维度），无法区分的默认 manual
UPDATE `reports` r
  JOIN `execution_record` er ON r.`execution_id` = er.`execution_id`
  JOIN `execution_jobs` ej ON ej.`id` = er.`job_id`
SET r.`user_id` = COALESCE(r.`user_id`, ej.`user_id`),
    r.`trigger_type` = COALESCE(r.`trigger_type`, 'manual')
WHERE r.`user_id` IS NULL OR r.`trigger_type` IS NULL;

UPDATE `reports` r
  JOIN `execution_jobs` ej ON ej.`batch_id` = r.`batch_id`
SET r.`user_id` = COALESCE(r.`user_id`, ej.`user_id`),
    r.`trigger_type` = COALESCE(r.`trigger_type`, 'manual')
WHERE r.`batch_id` IS NOT NULL AND (r.`user_id` IS NULL OR r.`trigger_type` IS NULL);

-- 6) 测试计划报告表：每次计划执行一条，状态 running / completed / cancel
CREATE TABLE IF NOT EXISTS `plan_reports` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '计划报告ID',
  `plan_id` varchar(64) DEFAULT NULL COMMENT '测试计划ID（计划删除后仍保留历史）',
  `plan_name` varchar(255) NOT NULL DEFAULT '' COMMENT '计划名称快照',
  `batch_id` varchar(128) NOT NULL COMMENT '批次ID（关联执行记录与合并报告）',
  `name` varchar(255) NOT NULL DEFAULT '' COMMENT '计划报告名称（可修改）',
  `project_id` varchar(64) DEFAULT NULL COMMENT '所属项目ID',
  `environment_id` varchar(64) DEFAULT NULL COMMENT '本次计划执行环境ID（空=跟随用例环境）',
  `user_id` bigint DEFAULT NULL COMMENT '执行人用户ID（定时任务取任务负责人）',
  `trigger_type` varchar(16) NOT NULL DEFAULT 'manual' COMMENT '执行方式: manual/scheduled',
  `status` varchar(16) NOT NULL DEFAULT 'running' COMMENT '状态: running/completed/cancel',
  `started_at` datetime DEFAULT NULL COMMENT '开始时间',
  `finished_at` datetime DEFAULT NULL COMMENT '结束时间',
  `duration` bigint DEFAULT NULL COMMENT '耗时（毫秒，结束-开始）',
  `total_cases` int NOT NULL DEFAULT '0' COMMENT '用例总数',
  `success_count` int NOT NULL DEFAULT '0' COMMENT '成功数',
  `failed_count` int NOT NULL DEFAULT '0' COMMENT '失败数',
  `cancel_count` int NOT NULL DEFAULT '0' COMMENT '取消数',
  `merged_report_path` varchar(512) DEFAULT NULL COMMENT '合并报告文件标识',
  `result` varchar(1000) DEFAULT NULL COMMENT '合并报告访问地址',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_plan_reports_batch_id` (`batch_id`),
  KEY `idx_plan_reports_plan_id` (`plan_id`),
  KEY `idx_plan_reports_project_id` (`project_id`),
  KEY `idx_plan_reports_status` (`status`),
  KEY `idx_plan_reports_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='测试计划报告表';
