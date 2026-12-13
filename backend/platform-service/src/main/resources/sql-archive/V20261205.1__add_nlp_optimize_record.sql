-- AI 优化采纳率：每次 NLP 优化成功返回时记一条，用户应用 / 放弃后回填采纳情况
CREATE TABLE IF NOT EXISTS `nlp_optimize_record` (
  `id` VARCHAR(64) NOT NULL,
  `user_id` VARCHAR(64) DEFAULT NULL COMMENT '发起优化的用户',
  `project_id` VARCHAR(64) DEFAULT NULL COMMENT '所属项目',
  `case_id` VARCHAR(64) DEFAULT NULL COMMENT '应用后写入的用例（创建页在创建成功后才有）',
  `source` VARCHAR(16) NOT NULL COMMENT '入口：create（创建页）/ detail（用例详情）',
  `mode` VARCHAR(16) NOT NULL COMMENT 'full / rewrite',
  `status` VARCHAR(16) NOT NULL DEFAULT 'shown' COMMENT 'shown（已展示待定）/ applied（已应用）/ discarded（已放弃）',
  `ai_step_count` INT NOT NULL DEFAULT 0 COMMENT 'AI 产出的步骤数',
  `adopted_step_count` INT DEFAULT NULL COMMENT '应用时原样保留的 AI 步骤数',
  `original_nlp` MEDIUMTEXT COMMENT 'AI 优化后的步骤文本（一步一行）',
  `final_nlp` MEDIUMTEXT COMMENT '应用时的最终步骤文本',
  `duration_ms` INT DEFAULT NULL COMMENT '优化耗时（毫秒）',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` TINYINT(1) NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  INDEX `idx_nlp_optimize_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='NLP 优化记录（采纳率统计）';
