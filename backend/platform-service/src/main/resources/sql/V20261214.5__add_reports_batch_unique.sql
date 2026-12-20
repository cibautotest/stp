-- 批次收尾改为定时扫描后，用唯一索引保证同一批次只生成一份合并报告（BATCH 类型）
-- 先清理历史重复行：同一 batch_id 的多条 BATCH 报告只保留 id 最大的一条
DELETE r FROM `reports` r
  JOIN (
    SELECT `batch_id`, MAX(`id`) AS keep_id
    FROM `reports`
    WHERE `type` = 'BATCH' AND `batch_id` IS NOT NULL
    GROUP BY `batch_id`
    HAVING COUNT(*) > 1
  ) d ON r.`batch_id` = d.`batch_id` AND r.`type` = 'BATCH' AND r.`id` <> d.keep_id;

ALTER TABLE `reports`
  ADD UNIQUE KEY `uk_reports_batch_type` (`batch_id`, `type`);
