-- AI 配置拆分执行规划模型与视觉识别模型：视觉识别模型独立配置（Midscene insight 槽位），
-- 四个字段全空表示未配置视觉识别模型（执行时沿用执行规划模型）。
ALTER TABLE `ai_config`
  ADD COLUMN `vision_base_url` varchar(255) DEFAULT NULL COMMENT '视觉识别模型 API 地址' AFTER `exec_model_family`,
  ADD COLUMN `vision_api_key` varchar(512) DEFAULT NULL COMMENT '视觉识别模型 API 密钥' AFTER `vision_base_url`,
  ADD COLUMN `vision_model_name` varchar(100) DEFAULT NULL COMMENT '视觉识别模型名称' AFTER `vision_api_key`,
  ADD COLUMN `vision_model_family` varchar(50) DEFAULT NULL COMMENT '视觉识别模型家族（Midscene 家族标识，如 qwen3-vl）' AFTER `vision_model_name`;
