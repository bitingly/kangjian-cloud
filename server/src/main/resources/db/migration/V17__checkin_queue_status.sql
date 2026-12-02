-- 签到队列状态:叫号大屏需要区分"等待中 / 已叫号 / 检查中 / 已完成"
ALTER TABLE `app_checkin`
    ADD COLUMN `queue_status` TINYINT NOT NULL DEFAULT 0 COMMENT '0等待 1已叫号 2检查中 3已完成' AFTER `queue_no`,
    ADD COLUMN `call_time`    DATETIME DEFAULT NULL COMMENT '叫号时间' AFTER `queue_status`;

CREATE INDEX `idx_checkin_store_date_status` ON `app_checkin` (`store_id`, `checkin_date`, `queue_status`);
