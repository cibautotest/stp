-- 执行记录：报告步骤表（步骤元数据 + 截图相对路径）与用例最近报告关联
CREATE TABLE IF NOT EXISTS `report_step` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `report_id` bigint NOT NULL COMMENT '所属报告ID（reports.id）',
  `execution_id` varchar(128) DEFAULT NULL COMMENT '执行ID（冗余便于排障）',
  `step_index` int NOT NULL COMMENT '步骤序号（从 1 开始）',
  `label` varchar(500) NOT NULL COMMENT '步骤文案（NLP 行 / YAML task name / CODE 代码行 / 登录步骤）',
  `phase` varchar(16) NOT NULL DEFAULT 'business' COMMENT '阶段: login/business',
  `status` varchar(16) NOT NULL DEFAULT 'pending' COMMENT '状态: pending/success/error（running 由查询时推导）',
  `duration_ms` bigint DEFAULT NULL COMMENT '步骤耗时（毫秒）',
  `error_message` varchar(1000) DEFAULT NULL COMMENT '失败原因',
  `screenshot_path` varchar(255) DEFAULT NULL COMMENT '截图相对路径 {reportId}/{index}.jpg',
  `screenshot_updated_at` datetime DEFAULT NULL COMMENT '截图最后更新时间（用于 URL 版本参数）',
  `started_at` datetime DEFAULT NULL COMMENT '步骤开始时间（按耗时推算）',
  `finished_at` datetime DEFAULT NULL COMMENT '步骤结束时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_rs_report_index` (`report_id`, `step_index`),
  KEY `idx_rs_execution` (`execution_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='报告步骤执行记录';

ALTER TABLE `test_cases`
  ADD COLUMN `last_report_id` bigint DEFAULT NULL COMMENT '最近一次手动/创建即执行/批量执行报告ID（测试计划内报告不写入）' AFTER `html_report_path`;
