-- 用例参数化与多环境：新增环境表、分片缓存表，及用例/项目/执行记录新增列（仅新增，不影响历史数据）
CREATE TABLE IF NOT EXISTS `environments` (
  `id` VARCHAR(64) NOT NULL,
  `project_id` VARCHAR(64) NOT NULL COMMENT '所属项目',
  `name` VARCHAR(50) NOT NULL COMMENT '环境名称（如 SIT / UAT / 灰度）',
  `description` VARCHAR(255) DEFAULT NULL COMMENT '环境描述',
  `base_url` VARCHAR(255) DEFAULT NULL COMMENT '被测系统基础地址（等价于 variables.baseUrl，后者优先）',
  `variables` TEXT COMMENT '环境变量 JSON 对象（key-value，均为字符串）',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` TINYINT(1) NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  INDEX `idx_project_id` (`project_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目测试环境';

-- 含占位符用例的 Midscene 缓存按 (case_id, cache_key) 分片存储；不含占位符的用例仍使用 test_cases.cache_content
CREATE TABLE IF NOT EXISTS `case_caches` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `case_id` VARCHAR(64) NOT NULL COMMENT '用例ID',
  `cache_key` VARCHAR(64) NOT NULL COMMENT '缓存分片标识（env_{环境ID} / base）',
  `content` LONGTEXT COMMENT 'Midscene 缓存内容',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_case_cache` (`case_id`, `cache_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用例分片缓存';

ALTER TABLE `test_cases`
  ADD COLUMN `params` TEXT COMMENT '用例参数定义 JSON 数组 [{name, defaultValue, desc}]' AFTER `description`;

ALTER TABLE `projects`
  ADD COLUMN `last_environment_id` VARCHAR(64) DEFAULT NULL COMMENT '项目当前环境ID（项目共享一份）' AFTER `api_exchange_kafka_enabled`;

ALTER TABLE `execution_record`
  ADD COLUMN `environment_id` VARCHAR(64) DEFAULT NULL COMMENT '本次执行使用的环境ID' AFTER `dispatched_content_hash`,
  ADD COLUMN `params_snapshot` TEXT COMMENT '本次执行最终解析出的参数值快照（JSON 对象）' AFTER `environment_id`;
