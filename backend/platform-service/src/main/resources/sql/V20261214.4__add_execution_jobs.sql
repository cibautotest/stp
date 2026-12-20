-- 平台统一调度执行节点：平台侧作业队列、引擎镜像版本、项目执行方式、执行账本关联作业
-- 作业（execution_job）：一个执行单元 = 单用例一个作业；批量 / 测试计划 / 定时任务共用一个作业（容器内串行）
CREATE TABLE IF NOT EXISTS `execution_jobs` (
  `id` varchar(128) NOT NULL COMMENT '作业ID，平台生成',
  `trigger_type` varchar(16) NOT NULL COMMENT '触发类型: SINGLE/DEBUG/CREATE_AND_EXECUTE/BATCH/PLAN',
  `batch_id` varchar(128) DEFAULT NULL COMMENT '批次ID（批量 / 计划 / 定时任务）',
  `plan_id` varchar(64) DEFAULT NULL COMMENT '测试计划ID（计划执行时）',
  `project_id` varchar(64) DEFAULT NULL COMMENT '所属项目ID',
  `user_id` bigint DEFAULT NULL COMMENT '发起用户ID',
  `status` varchar(16) NOT NULL DEFAULT 'QUEUED' COMMENT '作业状态: QUEUED/DISPATCHED/RUNNING/SUCCESS/FAILED/CANCELLED',
  `sealed` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否已封口：封口后才能被节点领取（批量需等全部用例提交完）',
  `node_id` varchar(64) DEFAULT NULL COMMENT '领取该作业的执行节点ID',
  `engine_version` varchar(255) DEFAULT NULL COMMENT '入队时的引擎镜像（完整镜像地址，与节点上报的本地镜像比对）',
  `item_count` int NOT NULL DEFAULT '0' COMMENT '作业内用例数',
  `expected_total` int DEFAULT NULL COMMENT '批次期望完成的用例总数（计划结果统计用；提交失败的计入失败）',
  `max_runtime_sec` int NOT NULL DEFAULT '0' COMMENT '作业最大运行时长（秒）= 各用例超时之和 + 600，agent 超时停止容器',
  `missed_heartbeats` int NOT NULL DEFAULT '0' COMMENT '节点在线但未上报本作业的连续心跳次数（对账用）',
  `cancel_requested` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否已请求取消',
  `error` varchar(1000) DEFAULT NULL COMMENT '作业级错误原因',
  `merged_report_id` varchar(128) DEFAULT NULL COMMENT '合并报告在平台的文件标识',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '入队时间',
  `dispatched_at` datetime DEFAULT NULL COMMENT '被节点领取的时间',
  `started_at` datetime DEFAULT NULL COMMENT '节点上报 STARTED 的时间',
  `finished_at` datetime DEFAULT NULL COMMENT '到达终态的时间',
  PRIMARY KEY (`id`),
  KEY `idx_ej_status_created` (`status`, `created_at`),
  KEY `idx_ej_node` (`node_id`),
  KEY `idx_ej_batch` (`batch_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='平台侧执行作业';

-- 作业内的用例项：保存平台组装好的完整执行请求，节点领取时原样写进容器的 job.json
CREATE TABLE IF NOT EXISTS `execution_job_items` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `job_id` varchar(128) NOT NULL COMMENT '作业ID',
  `seq` int NOT NULL COMMENT '作业内顺序（从 1 开始，即提交顺序）',
  `execution_id` varchar(128) NOT NULL COMMENT '平台预生成的执行ID',
  `request_json` mediumtext NOT NULL COMMENT '下发执行引擎的完整请求（JSON）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_eji_job_seq` (`job_id`, `seq`),
  UNIQUE KEY `uk_eji_execution_id` (`execution_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='执行作业内的用例项';

-- 引擎镜像版本：is_current = 1 的那一行是当前版本，发布即切换
CREATE TABLE IF NOT EXISTS `engine_image_versions` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `image` varchar(255) NOT NULL COMMENT '镜像完整地址（含标签），如 registry/stp/execute-service:1.0.0',
  `version` varchar(64) NOT NULL COMMENT '版本号（唯一）',
  `is_current` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否当前版本',
  `published_by` varchar(64) DEFAULT NULL COMMENT '发布人',
  `published_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发布时间',
  `remark` varchar(255) DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_eiv_version` (`version`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='执行引擎镜像版本';

-- 项目执行方式：PLATFORM（平台节点）/ LOCAL（本地执行机）
-- 已配置执行机地址的项目回填为 LOCAL，行为与变更前一致；其余项目默认走平台节点
ALTER TABLE `projects`
  ADD COLUMN `execution_mode` varchar(16) NOT NULL DEFAULT 'PLATFORM' COMMENT '执行方式: PLATFORM(平台节点)/LOCAL(本地执行机)' AFTER `execute_service_url`;
UPDATE `projects` SET `execution_mode` = 'LOCAL'
  WHERE `execute_service_url` IS NOT NULL AND TRIM(`execute_service_url`) <> '';

-- 执行账本关联作业与节点（平台节点链路的记录入队时为 PENDING，execute_service_url 为空）
ALTER TABLE `execution_record`
  ADD COLUMN `job_id` varchar(128) DEFAULT NULL COMMENT '平台节点链路所属的作业ID（本地执行机链路为空）' AFTER `params_snapshot`,
  ADD COLUMN `node_id` varchar(64) DEFAULT NULL COMMENT '实际执行该用例的执行节点ID' AFTER `job_id`,
  ADD KEY `idx_er_job_id` (`job_id`);
