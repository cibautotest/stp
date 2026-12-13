-- 登录方式启用开关：1=启用（平台统一登录阶段），0=禁用（由用例脚本自行登录）
ALTER TABLE `login_methods`
  ADD COLUMN `enabled` TINYINT(1) NOT NULL DEFAULT 1
  COMMENT '是否启用统一登录流程：1 启用 / 0 禁用（禁用时由用例脚本自行登录）'
  AFTER `cache_status`;
