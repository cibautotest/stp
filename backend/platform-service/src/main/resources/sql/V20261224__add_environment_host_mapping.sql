-- 环境域名解析映射：JSON 对象 {"域名": "IPv4"}，仅平台节点执行时由 agent 注入容器 --add-host（写入 /etc/hosts）
ALTER TABLE `environments`
  ADD COLUMN `host_mapping` longtext NULL COMMENT '域名解析映射 JSON 对象（域名 -> IPv4），平台节点执行时写入容器 /etc/hosts；本地执行机不生效' AFTER `variables`;
