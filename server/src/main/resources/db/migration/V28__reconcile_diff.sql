-- 对账差异表。
-- 对账的产出物不是"修好了",而是"查出了哪几笔不一致" —— 差异要留痕,等人处理。
--
-- 为什么不做成自动修复:自动改数据会把"支付回调丢了"这种真实故障
--   变成"每天凌晨被悄悄改对",问题一直存在但没人知道,直到某天金额对不上。
--   所以只落差异 + 告警,由人判断是补单、是渠道延迟,还是真的丢了钱。
--
-- 为什么不用唯一索引防重复:同一个 (日期,类型,单号) 可能在不同批次被再次查出,
--   这本身就是信息("上次报了,这次还报,说明还没处理")。所以只做查询去重,不做约束。

CREATE TABLE IF NOT EXISTS `oms_reconcile_diff` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `bill_date`      DATE            NOT NULL COMMENT '对账业务日',
  `diff_type`      VARCHAR(40)     NOT NULL COMMENT '差异类型,见 ReconcileDiffType',
  `order_no`       VARCHAR(32)     DEFAULT NULL,
  `pay_no`         VARCHAR(32)     DEFAULT NULL,
  `trade_no`       VARCHAR(64)     DEFAULT NULL COMMENT '渠道交易号',
  `local_amount`   DECIMAL(10,2)   DEFAULT NULL COMMENT '本地记录的金额',
  `channel_amount` DECIMAL(10,2)   DEFAULT NULL COMMENT '渠道侧金额',
  `detail`         VARCHAR(500)    DEFAULT NULL COMMENT '差异明细说明',
  `status`         TINYINT         NOT NULL DEFAULT 0 COMMENT '0待处理 1已确认 2已忽略',
  `handle_remark`  VARCHAR(255)    DEFAULT NULL COMMENT '处理结论',
  `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_recon_date` (`bill_date`),
  KEY `idx_recon_status` (`status`),
  KEY `idx_recon_order` (`order_no`),
  KEY `idx_recon_pay` (`pay_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='对账差异';
