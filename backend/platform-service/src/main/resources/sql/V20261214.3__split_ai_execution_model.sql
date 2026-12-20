-- AI 配置拆分"生成模型"与"执行模型"：执行模型由平台随执行请求下发给执行端，不再依赖执行端本地环境变量
-- 四个字段全空表示未配置执行模型（此时执行请求不带执行模型，执行端沿用自身配置）
ALTER TABLE `ai_config`
  ADD COLUMN `exec_base_url` varchar(255) DEFAULT NULL COMMENT '执行模型 API 地址' AFTER `code_screenshot_mode`,
  ADD COLUMN `exec_api_key` varchar(512) DEFAULT NULL COMMENT '执行模型 API 密钥' AFTER `exec_base_url`,
  ADD COLUMN `exec_model_name` varchar(100) DEFAULT NULL COMMENT '执行模型名称' AFTER `exec_api_key`,
  ADD COLUMN `exec_model_family` varchar(50) DEFAULT NULL COMMENT '执行模型家族（Midscene 家族标识，如 qwen3-vl）' AFTER `exec_model_name`;
