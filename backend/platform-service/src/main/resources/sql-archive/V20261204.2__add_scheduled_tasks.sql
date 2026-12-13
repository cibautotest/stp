-- 定时任务：任务定义 / 用例快照 / 运行实例（仅新增表，不改动既有表）
CREATE TABLE IF NOT EXISTS `scheduled_tasks` (
  `id`               VARCHAR(64)  NOT NULL COMMENT '任务ID',
  `project_id`       VARCHAR(64)  NOT NULL COMMENT '所属项目ID',
  `name`             VARCHAR(128) NOT NULL COMMENT '任务名称',
  `description`      VARCHAR(500) DEFAULT NULL COMMENT '任务描述',
  `target_type`      VARCHAR(16)  NOT NULL COMMENT '执行对象: PLAN(测试计划)/CASE(用例集)',
  `plan_id`          VARCHAR(64)  DEFAULT NULL COMMENT 'target_type=PLAN 时的计划ID',
  `cron_expression`  VARCHAR(64)  NOT NULL COMMENT 'cron 表达式(5段: 分 时 日 月 周)',
  `environment_id`   VARCHAR(64)  DEFAULT NULL COMMENT '执行环境ID(空=跟随用例/项目当前环境)',
  `owner_user_id`    BIGINT(20)   DEFAULT NULL COMMENT '创建者用户ID(执行机解析用)',
  `enabled`          TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否启用',
  `last_run_at`      DATETIME     DEFAULT NULL COMMENT '上次触发时间',
  `last_run_status`  VARCHAR(16)  DEFAULT NULL COMMENT '上次运行状态: RUNNING/SUCCESS/FAILED/SKIPPED/NO_CASES',
  `last_batch_id`    VARCHAR(128) DEFAULT NULL COMMENT '上次运行批次ID',
  `last_skipped_at`  DATETIME     DEFAULT NULL COMMENT '上次因重叠被跳过的时间',
  `last_error`       VARCHAR(1000) DEFAULT NULL COMMENT '上次失败原因摘要',
  `created_at`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted`          TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '逻辑删除标记',
  PRIMARY KEY (`id`),
  INDEX `idx_project_id` (`project_id`),
  INDEX `idx_enabled` (`enabled`),
  INDEX `idx_plan_id` (`plan_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='定时任务定义';

CREATE TABLE IF NOT EXISTS `scheduled_task_cases` (
  `id`          BIGINT(20)  NOT NULL AUTO_INCREMENT COMMENT '记录ID',
  `task_id`     VARCHAR(64) NOT NULL COMMENT '定时任务ID',
  `case_id`     VARCHAR(64) NOT NULL COMMENT '用例ID',
  `sort_order`  INT(11)     NOT NULL DEFAULT 0 COMMENT '排序序号',
  `created_at`  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_task_case` (`task_id`, `case_id`),
  INDEX `idx_task_id` (`task_id`),
  INDEX `idx_case_id` (`case_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='定时任务-用例快照';

CREATE TABLE IF NOT EXISTS `scheduled_task_run` (
  `id`             VARCHAR(64)  NOT NULL COMMENT '运行实例ID',
  `task_id`        VARCHAR(64)  NOT NULL COMMENT '定时任务ID',
  `batch_id`       VARCHAR(128) DEFAULT NULL COMMENT '本次批次ID',
  `trigger_source` VARCHAR(16)  NOT NULL DEFAULT 'CRON' COMMENT '触发来源: CRON/MANUAL',
  `status`         VARCHAR(16)  NOT NULL COMMENT '状态: RUNNING/SUCCESS/FAILED/SKIPPED/NO_CASES',
  `total_cases`    INT(11)      NOT NULL DEFAULT 0 COMMENT '本次计划执行用例数',
  `success_count`  INT(11)      NOT NULL DEFAULT 0 COMMENT '成功数',
  `failed_count`   INT(11)      NOT NULL DEFAULT 0 COMMENT '失败数',
  `trigger_time`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '触发时间',
  `finished_at`    DATETIME     DEFAULT NULL COMMENT '结束时间',
  `error_message`  VARCHAR(1000) DEFAULT NULL COMMENT '失败/跳过/剔除说明',
  PRIMARY KEY (`id`),
  INDEX `idx_task_id` (`task_id`),
  INDEX `idx_status` (`status`),
  INDEX `idx_batch_id` (`batch_id`),
  INDEX `idx_trigger_time` (`trigger_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='定时任务运行实例';
