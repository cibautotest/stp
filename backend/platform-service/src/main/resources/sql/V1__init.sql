-- ============================================================
-- 智能测试中台 - 数据库结构基线（Flyway V1）
-- 生成方式: mysqldump --no-data 自已建库导出（30 张表），
--           并移除 SQL_LOG_BIN / GTID_PURGED 语句（Flyway 在事务内执行，禁止修改这两项）
-- 用途: 全新环境由 Flyway 一次性建库；已建库由 baseline 20261208 跳过本脚本
-- 约定: 本文件视为只读基线，后续结构变更请新增 V<yyyyMMdd>__<desc>.sql（版本号 > 20261208）
-- 历史增量脚本已归档到 sql/archive/，仅作追溯，不参与 Flyway 执行
-- ============================================================

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;
DROP TABLE IF EXISTS `QRTZ_BLOB_TRIGGERS`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `QRTZ_BLOB_TRIGGERS` (
  `SCHED_NAME` varchar(120) NOT NULL,
  `TRIGGER_NAME` varchar(200) NOT NULL,
  `TRIGGER_GROUP` varchar(200) NOT NULL,
  `BLOB_DATA` blob,
  PRIMARY KEY (`SCHED_NAME`,`TRIGGER_NAME`,`TRIGGER_GROUP`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `QRTZ_CALENDARS`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `QRTZ_CALENDARS` (
  `SCHED_NAME` varchar(120) NOT NULL,
  `CALENDAR_NAME` varchar(200) NOT NULL,
  `CALENDAR` blob NOT NULL,
  PRIMARY KEY (`SCHED_NAME`,`CALENDAR_NAME`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `QRTZ_CRON_TRIGGERS`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `QRTZ_CRON_TRIGGERS` (
  `SCHED_NAME` varchar(120) NOT NULL,
  `TRIGGER_NAME` varchar(200) NOT NULL,
  `TRIGGER_GROUP` varchar(200) NOT NULL,
  `CRON_EXPRESSION` varchar(120) NOT NULL,
  `TIME_ZONE_ID` varchar(80) DEFAULT NULL,
  PRIMARY KEY (`SCHED_NAME`,`TRIGGER_NAME`,`TRIGGER_GROUP`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `QRTZ_FIRED_TRIGGERS`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `QRTZ_FIRED_TRIGGERS` (
  `SCHED_NAME` varchar(120) NOT NULL,
  `ENTRY_ID` varchar(95) NOT NULL,
  `TRIGGER_NAME` varchar(200) NOT NULL,
  `TRIGGER_GROUP` varchar(200) NOT NULL,
  `INSTANCE_NAME` varchar(200) NOT NULL,
  `FIRED_TIME` bigint NOT NULL,
  `SCHED_TIME` bigint NOT NULL,
  `PRIORITY` int NOT NULL,
  `STATE` varchar(16) NOT NULL,
  `JOB_NAME` varchar(200) DEFAULT NULL,
  `JOB_GROUP` varchar(200) DEFAULT NULL,
  `IS_NONCONCURRENT` varchar(1) DEFAULT NULL,
  `REQUESTS_RECOVERY` varchar(1) DEFAULT NULL,
  PRIMARY KEY (`SCHED_NAME`,`ENTRY_ID`),
  KEY `IDX_QRTZ_FT_TRIG_INST_NAME` (`SCHED_NAME`,`INSTANCE_NAME`),
  KEY `IDX_QRTZ_FT_INST_JOB_REQ_RCVRY` (`SCHED_NAME`,`INSTANCE_NAME`,`REQUESTS_RECOVERY`),
  KEY `IDX_QRTZ_FT_J_G` (`SCHED_NAME`,`JOB_NAME`,`JOB_GROUP`),
  KEY `IDX_QRTZ_FT_JG` (`SCHED_NAME`,`JOB_GROUP`),
  KEY `IDX_QRTZ_FT_T_G` (`SCHED_NAME`,`TRIGGER_NAME`,`TRIGGER_GROUP`),
  KEY `IDX_QRTZ_FT_TG` (`SCHED_NAME`,`TRIGGER_GROUP`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `QRTZ_JOB_DETAILS`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `QRTZ_JOB_DETAILS` (
  `SCHED_NAME` varchar(120) NOT NULL,
  `JOB_NAME` varchar(200) NOT NULL,
  `JOB_GROUP` varchar(200) NOT NULL,
  `DESCRIPTION` varchar(250) DEFAULT NULL,
  `JOB_CLASS_NAME` varchar(250) NOT NULL,
  `IS_DURABLE` varchar(1) NOT NULL,
  `IS_NONCONCURRENT` varchar(1) NOT NULL,
  `IS_UPDATE_DATA` varchar(1) NOT NULL,
  `REQUESTS_RECOVERY` varchar(1) NOT NULL,
  `JOB_DATA` blob,
  PRIMARY KEY (`SCHED_NAME`,`JOB_NAME`,`JOB_GROUP`),
  KEY `IDX_QRTZ_J_REQ_RECOVERY` (`SCHED_NAME`,`REQUESTS_RECOVERY`),
  KEY `IDX_QRTZ_J_GRP` (`SCHED_NAME`,`JOB_GROUP`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `QRTZ_LOCKS`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `QRTZ_LOCKS` (
  `SCHED_NAME` varchar(120) NOT NULL,
  `LOCK_NAME` varchar(40) NOT NULL,
  PRIMARY KEY (`SCHED_NAME`,`LOCK_NAME`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `QRTZ_PAUSED_TRIGGER_GRPS`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `QRTZ_PAUSED_TRIGGER_GRPS` (
  `SCHED_NAME` varchar(120) NOT NULL,
  `TRIGGER_GROUP` varchar(200) NOT NULL,
  PRIMARY KEY (`SCHED_NAME`,`TRIGGER_GROUP`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `QRTZ_SCHEDULER_STATE`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `QRTZ_SCHEDULER_STATE` (
  `SCHED_NAME` varchar(120) NOT NULL,
  `INSTANCE_NAME` varchar(200) NOT NULL,
  `LAST_CHECKIN_TIME` bigint NOT NULL,
  `CHECKIN_INTERVAL` bigint NOT NULL,
  PRIMARY KEY (`SCHED_NAME`,`INSTANCE_NAME`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `QRTZ_SIMPLE_TRIGGERS`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `QRTZ_SIMPLE_TRIGGERS` (
  `SCHED_NAME` varchar(120) NOT NULL,
  `TRIGGER_NAME` varchar(200) NOT NULL,
  `TRIGGER_GROUP` varchar(200) NOT NULL,
  `REPEAT_COUNT` bigint NOT NULL,
  `REPEAT_INTERVAL` bigint NOT NULL,
  `TIMES_TRIGGERED` bigint NOT NULL,
  PRIMARY KEY (`SCHED_NAME`,`TRIGGER_NAME`,`TRIGGER_GROUP`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `QRTZ_SIMPROP_TRIGGERS`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `QRTZ_SIMPROP_TRIGGERS` (
  `SCHED_NAME` varchar(120) NOT NULL,
  `TRIGGER_NAME` varchar(200) NOT NULL,
  `TRIGGER_GROUP` varchar(200) NOT NULL,
  `STR_PROP_1` varchar(512) DEFAULT NULL,
  `STR_PROP_2` varchar(512) DEFAULT NULL,
  `STR_PROP_3` varchar(512) DEFAULT NULL,
  `INT_PROP_1` int DEFAULT NULL,
  `INT_PROP_2` int DEFAULT NULL,
  `LONG_PROP_1` bigint DEFAULT NULL,
  `LONG_PROP_2` bigint DEFAULT NULL,
  `DEC_PROP_1` decimal(13,4) DEFAULT NULL,
  `DEC_PROP_2` decimal(13,4) DEFAULT NULL,
  `BOOL_PROP_1` varchar(1) DEFAULT NULL,
  `BOOL_PROP_2` varchar(1) DEFAULT NULL,
  PRIMARY KEY (`SCHED_NAME`,`TRIGGER_NAME`,`TRIGGER_GROUP`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `QRTZ_TRIGGERS`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `QRTZ_TRIGGERS` (
  `SCHED_NAME` varchar(120) NOT NULL,
  `TRIGGER_NAME` varchar(200) NOT NULL,
  `TRIGGER_GROUP` varchar(200) NOT NULL,
  `JOB_NAME` varchar(200) NOT NULL,
  `JOB_GROUP` varchar(200) NOT NULL,
  `DESCRIPTION` varchar(250) DEFAULT NULL,
  `NEXT_FIRE_TIME` bigint DEFAULT NULL,
  `PREV_FIRE_TIME` bigint DEFAULT NULL,
  `PRIORITY` int DEFAULT NULL,
  `TRIGGER_STATE` varchar(16) NOT NULL,
  `TRIGGER_TYPE` varchar(8) NOT NULL,
  `START_TIME` bigint NOT NULL,
  `END_TIME` bigint DEFAULT NULL,
  `CALENDAR_NAME` varchar(200) DEFAULT NULL,
  `MISFIRE_INSTR` smallint DEFAULT NULL,
  `JOB_DATA` blob,
  PRIMARY KEY (`SCHED_NAME`,`TRIGGER_NAME`,`TRIGGER_GROUP`),
  KEY `IDX_QRTZ_T_J` (`SCHED_NAME`,`JOB_NAME`,`JOB_GROUP`),
  KEY `IDX_QRTZ_T_JG` (`SCHED_NAME`,`JOB_GROUP`),
  KEY `IDX_QRTZ_T_C` (`SCHED_NAME`,`CALENDAR_NAME`),
  KEY `IDX_QRTZ_T_G` (`SCHED_NAME`,`TRIGGER_GROUP`),
  KEY `IDX_QRTZ_T_STATE` (`SCHED_NAME`,`TRIGGER_STATE`),
  KEY `IDX_QRTZ_T_N_STATE` (`SCHED_NAME`,`TRIGGER_NAME`,`TRIGGER_GROUP`,`TRIGGER_STATE`),
  KEY `IDX_QRTZ_T_N_G_STATE` (`SCHED_NAME`,`TRIGGER_GROUP`,`TRIGGER_STATE`),
  KEY `IDX_QRTZ_T_NEXT_FIRE_TIME` (`SCHED_NAME`,`NEXT_FIRE_TIME`),
  KEY `IDX_QRTZ_T_NFT_ST` (`SCHED_NAME`,`TRIGGER_STATE`,`NEXT_FIRE_TIME`),
  KEY `IDX_QRTZ_T_NFT_MISFIRE` (`SCHED_NAME`,`MISFIRE_INSTR`,`NEXT_FIRE_TIME`),
  KEY `IDX_QRTZ_T_NFT_ST_MISFIRE` (`SCHED_NAME`,`MISFIRE_INSTR`,`NEXT_FIRE_TIME`,`TRIGGER_STATE`),
  KEY `IDX_QRTZ_T_NFT_ST_MISFIRE_GRP` (`SCHED_NAME`,`MISFIRE_INSTR`,`NEXT_FIRE_TIME`,`TRIGGER_GROUP`,`TRIGGER_STATE`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `ai_config`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ai_config` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '配置ID',
  `base_url` varchar(256) NOT NULL DEFAULT 'https://dashscope.aliyuncs.com/compatible-mode/v1' COMMENT 'Midscene 模型 API 地址',
  `api_key` varchar(256) NOT NULL DEFAULT '' COMMENT 'API Key',
  `model_name` varchar(128) NOT NULL DEFAULT 'qwen3-vl-plus' COMMENT '模型名称',
  `model_family` varchar(64) NOT NULL DEFAULT 'qwen3-vl' COMMENT '模型家族',
  `browser_headless` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否使用 Headless 模式 0-否 1-是',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `code_screenshot_mode` varchar(8) DEFAULT 'ERROR' COMMENT 'CODE执行截图模式: ERROR/ALL',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=52 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI 配置表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `api_exchange`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `api_exchange` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `report_id` bigint DEFAULT NULL COMMENT '关联报告ID',
  `request_id` varchar(128) NOT NULL,
  `execution_id` varchar(128) NOT NULL,
  `case_id` varchar(64) NOT NULL,
  `trace_id` varchar(255) NOT NULL,
  `segment_id` varchar(255) DEFAULT NULL,
  `method` varchar(16) NOT NULL,
  `url` varchar(2048) NOT NULL,
  `resource_type` varchar(32) DEFAULT NULL,
  `status_code` int DEFAULT NULL,
  `duration_ms` bigint DEFAULT NULL,
  `content_type` varchar(255) DEFAULT NULL,
  `request_headers` mediumtext,
  `request_body_base64` mediumtext,
  `request_body_truncated` tinyint(1) NOT NULL DEFAULT '0',
  `response_headers` mediumtext,
  `response_body_base64` mediumtext,
  `response_body_truncated` tinyint(1) NOT NULL DEFAULT '0',
  `error_message` varchar(1024) DEFAULT NULL,
  `started_at` datetime(3) DEFAULT NULL,
  `completed_at` datetime(3) DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_api_exchange_execution_request` (`execution_id`,`request_id`),
  KEY `idx_api_exchange_execution` (`execution_id`),
  KEY `idx_api_exchange_trace` (`trace_id`),
  KEY `idx_api_exchange_report` (`report_id`)
) ENGINE=InnoDB AUTO_INCREMENT=952 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `case_caches`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `case_caches` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `case_id` varchar(64) NOT NULL COMMENT '用例ID',
  `cache_key` varchar(64) NOT NULL COMMENT '缓存分片标识（env_{环境ID} / base）',
  `content` longtext COMMENT 'Midscene 缓存内容',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_case_cache` (`case_id`,`cache_key`)
) ENGINE=InnoDB AUTO_INCREMENT=54 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用例分片缓存';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `case_directories`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `case_directories` (
  `id` varchar(64) NOT NULL,
  `project_id` varchar(64) NOT NULL,
  `parent_id` varchar(64) DEFAULT NULL,
  `name` varchar(128) NOT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint(1) NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `idx_project_id` (`project_id`),
  KEY `idx_parent_id` (`parent_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='测试用例目录';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `environments`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `environments` (
  `id` varchar(64) NOT NULL,
  `project_id` varchar(64) NOT NULL COMMENT '所属项目',
  `name` varchar(50) NOT NULL COMMENT '环境名称（如 SIT / UAT / 灰度）',
  `description` varchar(255) DEFAULT NULL COMMENT '环境描述',
  `base_url` varchar(255) DEFAULT NULL COMMENT '被测系统基础地址（等价于 variables.baseUrl，后者优先）',
  `default_login_method_id` varchar(64) DEFAULT NULL COMMENT 'é»˜è®¤ç™»å½•è´¦æˆ·ID(login_methods.id)',
  `variables` longtext COMMENT '环境变量（嵌套 JSON 对象；叶子保留原类型；引用路径如 贷款[0].主贷人.姓名）',
  `variable_sources` longtext COMMENT 'å˜é‡æ¥æº JSON å¯¹è±¡ï¼ˆå˜é‡è·¯å¾„ â†’ manual/import/pluginï¼‰',
  `variable_desc` varchar(2000) DEFAULT NULL COMMENT '环境变量描述（JSON 对象：变量名→描述）',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint(1) NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `idx_project_id` (`project_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='项目测试环境';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `execution_record`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `execution_record` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '记录ID',
  `case_id` varchar(64) NOT NULL COMMENT '关联用例ID',
  `batch_id` varchar(128) DEFAULT NULL COMMENT '批次ID（批量执行时关联）',
  `execution_id` varchar(128) NOT NULL COMMENT 'Execute Service 返回的 executionId',
  `status` varchar(32) NOT NULL DEFAULT 'RUNNING' COMMENT '执行状态: PENDING/RUNNING/SUCCESS/FAILED',
  `duration` bigint DEFAULT NULL COMMENT '执行耗时（毫秒）',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `execute_service_url` varchar(512) DEFAULT NULL COMMENT '本次执行实际使用的执行机服务地址',
  `dispatched_content_hash` varchar(64) DEFAULT NULL COMMENT '执行下发时的用例内容哈希(sha256: nlp+yamlFlow)',
  `environment_id` varchar(64) DEFAULT NULL COMMENT '本次执行使用的环境ID',
  `params_snapshot` text COMMENT '本次执行最终解析出的参数值快照（JSON 对象）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_execution_id` (`execution_id`),
  KEY `idx_case_id` (`case_id`),
  KEY `idx_batch_id` (`batch_id`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB AUTO_INCREMENT=316 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='执行记录表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `login_methods`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `login_methods` (
  `id` varchar(64) NOT NULL,
  `project_id` varchar(64) NOT NULL,
  `name` varchar(128) NOT NULL COMMENT '登录方式名称',
  `type` varchar(16) NOT NULL COMMENT '类型: none(免登录)/cas(CAS登录)/local(本地登录)',
  `login_url` varchar(512) DEFAULT NULL COMMENT '登录页地址',
  `role_name` varchar(64) DEFAULT NULL COMMENT '角色名（如 管理员/普通用户）',
  `username` varchar(128) DEFAULT NULL COMMENT '账号',
  `password` varchar(256) DEFAULT NULL COMMENT '密码（加密存储）',
  `steps_nlp` mediumtext COMMENT '登录补充步骤 NLP（图形验证码/弹窗处理等）',
  `yaml_script` mediumtext COMMENT '生成的登录 YAML 脚本',
  `cache_status` varchar(16) NOT NULL DEFAULT 'uncached' COMMENT '缓存状态: uncached/cached',
  `enabled` tinyint(1) NOT NULL DEFAULT '1',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint(1) NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `idx_project_id` (`project_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='项目登录方式';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `nlp_optimize_record`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `nlp_optimize_record` (
  `id` varchar(64) NOT NULL,
  `user_id` varchar(64) DEFAULT NULL COMMENT 'å‘èµ·ä¼˜åŒ–çš„ç”¨æˆ·',
  `project_id` varchar(64) DEFAULT NULL COMMENT 'æ‰€å±žé¡¹ç›®',
  `case_id` varchar(64) DEFAULT NULL COMMENT 'åº”ç”¨åŽå†™å…¥çš„ç”¨ä¾‹ï¼ˆåˆ›å»ºé¡µåœ¨åˆ›å»ºæˆåŠŸåŽæ‰æœ‰ï¼‰',
  `source` varchar(16) NOT NULL COMMENT 'å…¥å£ï¼šcreateï¼ˆåˆ›å»ºé¡µï¼‰/ detailï¼ˆç”¨ä¾‹è¯¦æƒ…ï¼‰',
  `mode` varchar(16) NOT NULL COMMENT 'full / rewrite',
  `status` varchar(16) NOT NULL DEFAULT 'shown' COMMENT 'shownï¼ˆå·²å±•ç¤ºå¾…å®šï¼‰/ appliedï¼ˆå·²åº”ç”¨ï¼‰/ discardedï¼ˆå·²æ”¾å¼ƒï¼‰',
  `ai_step_count` int NOT NULL DEFAULT '0' COMMENT 'AI äº§å‡ºçš„æ­¥éª¤æ•°',
  `adopted_step_count` int DEFAULT NULL COMMENT 'åº”ç”¨æ—¶åŽŸæ ·ä¿ç•™çš„ AI æ­¥éª¤æ•°',
  `original_nlp` mediumtext COMMENT 'AI ä¼˜åŒ–åŽçš„æ­¥éª¤æ–‡æœ¬ï¼ˆä¸€æ­¥ä¸€è¡Œï¼‰',
  `final_nlp` mediumtext COMMENT 'åº”ç”¨æ—¶çš„æœ€ç»ˆæ­¥éª¤æ–‡æœ¬',
  `duration_ms` int DEFAULT NULL COMMENT 'ä¼˜åŒ–è€—æ—¶ï¼ˆæ¯«ç§’ï¼‰',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint(1) NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `idx_nlp_optimize_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='NLP ä¼˜åŒ–è®°å½•ï¼ˆé‡‡çº³çŽ‡ç»Ÿè®¡ï¼‰';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `projects`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `projects` (
  `id` varchar(64) NOT NULL COMMENT '项目ID (UUID)',
  `name` varchar(128) NOT NULL COMMENT '项目名称',
  `description` varchar(512) DEFAULT '' COMMENT '项目描述',
  `created_by` bigint DEFAULT NULL COMMENT '创建人用户ID',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除标记 0-未删除 1-已删除',
  `execute_service_url` varchar(512) DEFAULT NULL COMMENT '项目默认执行机服务地址',
  `traffic_tagging_enabled` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否注入执行端 SW8/流量染色请求头',
  `api_exchange_kafka_enabled` tinyint(1) NOT NULL DEFAULT '0' COMMENT 'Whether to publish captured browser request/response exchanges to Kafka',
  `last_environment_id` varchar(64) DEFAULT NULL COMMENT '项目当前环境ID（项目共享一份）',
  `skywalking_graphql_url` varchar(512) DEFAULT NULL COMMENT '项目对应的 SkyWalking GraphQL 地址',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='项目管理表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `reports`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `reports` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '报告ID',
  `case_id` varchar(64) NOT NULL COMMENT '关联用例ID',
  `batch_id` varchar(128) DEFAULT NULL COMMENT '批次ID（批量执行关联）',
  `type` varchar(32) NOT NULL DEFAULT 'SINGLE' COMMENT '报告类型: SINGLE/BATCH',
  `name` varchar(255) NOT NULL DEFAULT '' COMMENT '报告名称',
  `project_id` varchar(64) DEFAULT NULL COMMENT '所属项目ID',
  `status` varchar(32) NOT NULL COMMENT '执行状态: SUCCESS/FAILED',
  `duration` bigint DEFAULT '0' COMMENT '执行时长(毫秒)',
  `nlp` text COMMENT '执行时的 NLP 指令',
  `url` varchar(512) DEFAULT NULL COMMENT '目标 URL',
  `yaml_flow` text COMMENT '任务流 YAML',
  `result` text COMMENT '执行结果 (JSON)',
  `error` text COMMENT '错误信息',
  `logs` mediumtext COMMENT '执行日志 (JSON Array)',
  `merged_report_path` varchar(512) DEFAULT NULL COMMENT '合并报告文件路径（BATCH类型）',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '报告生成时间',
  `directory_id` varchar(64) DEFAULT NULL COMMENT '所属用例目录ID',
  `execution_id` varchar(64) DEFAULT NULL COMMENT '执行ID（单次执行报告幂等键）',
  PRIMARY KEY (`id`),
  KEY `idx_case_id` (`case_id`),
  KEY `idx_batch_id` (`batch_id`),
  KEY `idx_type` (`type`),
  KEY `idx_project_id` (`project_id`),
  KEY `idx_status` (`status`),
  KEY `idx_created_at` (`created_at`),
  KEY `idx_report_directory_id` (`directory_id`),
  KEY `idx_reports_execution_id` (`execution_id`)
) ENGINE=InnoDB AUTO_INCREMENT=284 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='测试报告表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `root_cause_analysis`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `root_cause_analysis` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'analysis id',
  `report_id` bigint NOT NULL COMMENT 'related report id',
  `status` varchar(32) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/RUNNING/COMPLETED/FAILED',
  `model_name` varchar(128) DEFAULT NULL COMMENT 'AI model name',
  `prompt` longtext COMMENT 'prompt sent to AI model',
  `reasoning` longtext COMMENT 'model reasoning stream',
  `analysis` longtext COMMENT 'final root cause analysis',
  `error_message` text COMMENT 'AI analysis error',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'created time',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'updated time',
  PRIMARY KEY (`id`),
  KEY `idx_rca_report_id` (`report_id`),
  KEY `idx_rca_status` (`status`)
) ENGINE=InnoDB AUTO_INCREMENT=103 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI root cause analysis records';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `scheduled_task_cases`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `scheduled_task_cases` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '记录ID',
  `task_id` varchar(64) NOT NULL COMMENT '定时任务ID',
  `case_id` varchar(64) NOT NULL COMMENT '用例ID',
  `sort_order` int NOT NULL DEFAULT '0' COMMENT '排序序号',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_task_case` (`task_id`,`case_id`),
  KEY `idx_task_id` (`task_id`),
  KEY `idx_case_id` (`case_id`)
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='定时任务-用例快照';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `scheduled_task_run`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `scheduled_task_run` (
  `id` varchar(64) NOT NULL COMMENT '运行实例ID',
  `task_id` varchar(64) NOT NULL COMMENT '定时任务ID',
  `batch_id` varchar(128) DEFAULT NULL COMMENT '本次批次ID',
  `trigger_source` varchar(16) NOT NULL DEFAULT 'CRON' COMMENT '触发来源: CRON/MANUAL',
  `status` varchar(16) NOT NULL COMMENT '状态: RUNNING/SUCCESS/FAILED/SKIPPED/NO_CASES',
  `total_cases` int NOT NULL DEFAULT '0' COMMENT '本次计划执行用例数',
  `success_count` int NOT NULL DEFAULT '0' COMMENT '成功数',
  `failed_count` int NOT NULL DEFAULT '0' COMMENT '失败数',
  `trigger_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '触发时间',
  `finished_at` datetime DEFAULT NULL COMMENT '结束时间',
  `error_message` varchar(1000) DEFAULT NULL COMMENT '失败/跳过/剔除说明',
  PRIMARY KEY (`id`),
  KEY `idx_task_id` (`task_id`),
  KEY `idx_status` (`status`),
  KEY `idx_batch_id` (`batch_id`),
  KEY `idx_trigger_time` (`trigger_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='定时任务运行实例';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `scheduled_tasks`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `scheduled_tasks` (
  `id` varchar(64) NOT NULL COMMENT '任务ID',
  `project_id` varchar(64) NOT NULL COMMENT '所属项目ID',
  `name` varchar(128) NOT NULL COMMENT '任务名称',
  `description` varchar(500) DEFAULT NULL COMMENT '任务描述',
  `target_type` varchar(16) NOT NULL COMMENT '执行对象: PLAN(测试计划)/CASE(用例集)',
  `plan_id` varchar(64) DEFAULT NULL COMMENT 'target_type=PLAN 时的计划ID',
  `cron_expression` varchar(64) NOT NULL COMMENT 'cron 表达式(5段: 分 时 日 月 周)',
  `environment_id` varchar(64) DEFAULT NULL COMMENT '执行环境ID(空=跟随用例/项目当前环境)',
  `owner_user_id` bigint DEFAULT NULL COMMENT '创建者用户ID(执行机解析用)',
  `enabled` tinyint(1) NOT NULL DEFAULT '1' COMMENT '是否启用',
  `last_run_at` datetime DEFAULT NULL COMMENT '上次触发时间',
  `last_run_status` varchar(16) DEFAULT NULL COMMENT '上次运行状态: RUNNING/SUCCESS/FAILED/SKIPPED/NO_CASES',
  `last_batch_id` varchar(128) DEFAULT NULL COMMENT '上次运行批次ID',
  `last_skipped_at` datetime DEFAULT NULL COMMENT '上次因重叠被跳过的时间',
  `last_error` varchar(1000) DEFAULT NULL COMMENT '上次失败原因摘要',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除标记',
  PRIMARY KEY (`id`),
  KEY `idx_project_id` (`project_id`),
  KEY `idx_enabled` (`enabled`),
  KEY `idx_plan_id` (`plan_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='定时任务定义';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `test_cases`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `test_cases` (
  `id` varchar(64) NOT NULL COMMENT '用例ID (UUID)',
  `project_id` varchar(64) NOT NULL COMMENT '所属项目ID',
  `name` varchar(255) NOT NULL DEFAULT '' COMMENT '用例名称',
  `description` text COMMENT '用例描述（业务含义）',
  `params` text COMMENT '用例参数定义 JSON 数组 [{name, defaultValue, desc}]',
  `environment_id` varchar(64) DEFAULT NULL COMMENT '用例执行环境ID（environments.id，空=不使用环境）',
  `nlp` text NOT NULL COMMENT '自然语言测试步骤',
  `yaml_flow` text COMMENT '生成的 YAML 任务流',
  `script` longtext COMMENT '生成的 TypeScript 执行脚本',
  `url` varchar(512) DEFAULT NULL COMMENT '目标页面 URL',
  `variable_refs` text,
  `status` varchar(32) NOT NULL DEFAULT 'PENDING' COMMENT '用例状态: PENDING/RUNNING/SUCCESS/FAILED',
  `ai_config_snapshot` text COMMENT '执行时的 AI 配置快照 (JSON)',
  `executed_at` datetime DEFAULT NULL COMMENT '最近执行时间',
  `report_generated_at` datetime DEFAULT NULL COMMENT '报告生成时间',
  `html_report_path` varchar(512) DEFAULT NULL COMMENT 'HTML 报告路径',
  `full_report_path` varchar(512) DEFAULT NULL COMMENT '完整报告文件路径',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除标记',
  `directory_id` varchar(64) DEFAULT NULL COMMENT '所属用例目录ID',
  `login_method_id` varchar(64) DEFAULT NULL COMMENT '关联登录方式ID',
  `cache_content` longtext COMMENT 'Midscene UI 元素定位缓存内容',
  `execution_mode` varchar(16) NOT NULL DEFAULT 'NLP' COMMENT '默认执行方式：NLP 或 YAML',
  `script_status` varchar(16) DEFAULT 'NONE' COMMENT '录制脚本状态: NONE/RECORDED/STALE',
  `script_source_execution_id` varchar(64) DEFAULT NULL COMMENT '录制来源执行ID',
  `script_recorded_at` datetime DEFAULT NULL COMMENT '录制时间',
  PRIMARY KEY (`id`),
  KEY `idx_project_id` (`project_id`),
  KEY `idx_status` (`status`),
  KEY `idx_created_at` (`created_at`),
  KEY `idx_directory_id` (`directory_id`),
  KEY `idx_login_method_id` (`login_method_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='测试用例表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `test_plan_cases`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `test_plan_cases` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '记录ID',
  `plan_id` varchar(64) NOT NULL COMMENT '计划ID',
  `case_id` varchar(64) NOT NULL COMMENT '用例ID',
  `sort_order` int NOT NULL DEFAULT '0' COMMENT '排序序号',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_plan_case` (`plan_id`,`case_id`),
  KEY `idx_plan_id` (`plan_id`),
  KEY `idx_case_id` (`case_id`)
) ENGINE=InnoDB AUTO_INCREMENT=7 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='计划-用例关联表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `test_plans`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `test_plans` (
  `id` varchar(64) NOT NULL COMMENT '计划ID (UUID)',
  `project_id` varchar(64) NOT NULL COMMENT '所属项目ID',
  `name` varchar(128) NOT NULL COMMENT '计划名称',
  `description` varchar(512) DEFAULT '' COMMENT '计划描述',
  `status` varchar(32) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态: ACTIVE/ARCHIVED',
  `created_by` bigint DEFAULT NULL COMMENT '创建人用户ID',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除标记',
  `last_executed_at` datetime DEFAULT NULL COMMENT '上次执行时间',
  `last_execution_result` varchar(64) DEFAULT NULL COMMENT '上次执行结果: PASSED/FAILED/N_FAILED',
  `last_batch_id` varchar(128) DEFAULT NULL COMMENT '上次执行批次ID',
  PRIMARY KEY (`id`),
  KEY `idx_project_id` (`project_id`),
  KEY `idx_created_by` (`created_by`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='测试计划表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `user_projects`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `user_projects` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '记录ID',
  `user_id` bigint NOT NULL COMMENT '用户ID',
  `project_id` varchar(64) NOT NULL COMMENT '项目ID',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_project` (`user_id`,`project_id`),
  KEY `idx_user_id` (`user_id`),
  KEY `idx_project_id` (`project_id`)
) ENGINE=InnoDB AUTO_INCREMENT=103 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户-项目关联表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `users`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `users` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '用户ID',
  `username` varchar(64) NOT NULL COMMENT '用户名 (唯一)',
  `password` varchar(256) NOT NULL COMMENT '密码 (BCrypt 加密)',
  `display_name` varchar(128) DEFAULT '' COMMENT '显示名称',
  `role` varchar(32) NOT NULL DEFAULT 'general' COMMENT '角色: sysadmin / general',
  `status` tinyint(1) NOT NULL DEFAULT '1' COMMENT '状态: 0-禁用, 1-启用',
  `last_login_at` datetime DEFAULT NULL COMMENT '最后登录时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除标记',
  `execute_service_url` varchar(512) DEFAULT NULL COMMENT '用户专属执行机服务地址',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_username` (`username`),
  KEY `idx_role` (`role`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB AUTO_INCREMENT=53 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户表';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

