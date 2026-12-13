-- -------------------------------------------
-- 执行记录丢失收敛（一次性数据修复，非结构变更）
--
-- 背景：执行引擎的 execution 记录是内存态（MemoryExecutionStore），
-- 引擎重新部署/重启后历史 executionId 全部丢失，但平台 execution_record
-- 仍残留 RUNNING 记录，定时同步任务会每 10 秒查询执行机并持续报
-- 「执行记录不存在: xxx」，同时用例永久停留在 RUNNING。
--
-- 新版平台已能自动收敛（状态查询返回 4xx 时标记 FAILED），
-- 本脚本用于部署完成后一次性清理历史残留；只处理 30 分钟前的记录，
-- 避免误伤本次部署后新提交的任务。
-- -------------------------------------------

UPDATE `execution_record`
SET `status` = 'FAILED',
    `updated_at` = NOW()
WHERE `status` = 'RUNNING'
  AND `updated_at` < DATE_SUB(NOW(), INTERVAL 30 MINUTE);

UPDATE `test_cases` tc
JOIN `execution_record` er ON er.`case_id` = tc.`id`
SET tc.`status` = 'FAILED'
WHERE tc.`status` = 'RUNNING'
  AND tc.`deleted` = 0
  AND er.`status` = 'FAILED'
  AND er.`updated_at` >= DATE_SUB(NOW(), INTERVAL 1 DAY);
