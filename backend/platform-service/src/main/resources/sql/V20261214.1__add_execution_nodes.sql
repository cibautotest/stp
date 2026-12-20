-- 执行节点登记：节点凭证、并发容量、标签、状态、容量信息、本地引擎镜像、运行中作业、最近心跳时间
CREATE TABLE IF NOT EXISTS `execution_nodes` (
  `id` varchar(64) NOT NULL,
  `name` varchar(128) NOT NULL COMMENT '节点名称',
  `token` varchar(128) NOT NULL COMMENT '节点凭证（agent 接入令牌，明文）',
  `max_concurrent` int NOT NULL DEFAULT '2' COMMENT '并发容量：同时运行的作业容器数',
  `labels` text COMMENT '节点标签 JSON 对象（预留，默认不用）',
  `status` varchar(16) NOT NULL DEFAULT 'OFFLINE' COMMENT '状态: ONLINE(在线)/OFFLINE(离线)/DISABLED(已禁用)',
  `capacity_json` text COMMENT '容量信息 JSON（cpuCores、memoryMb）',
  `local_images` mediumtext COMMENT '本地已有的引擎镜像 JSON 数组',
  `running_job_ids` text COMMENT '运行中的作业 ID JSON 数组',
  `agent_version` varchar(64) DEFAULT NULL COMMENT 'agent 版本',
  `docker_version` varchar(64) DEFAULT NULL COMMENT '节点 Docker 版本',
  `last_heartbeat_at` datetime DEFAULT NULL COMMENT '最近心跳时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint(1) NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `idx_token` (`token`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='执行节点';
