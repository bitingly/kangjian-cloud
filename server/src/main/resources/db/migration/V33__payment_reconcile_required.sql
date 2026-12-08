ALTER TABLE oms_payment
    ADD COLUMN reconcile_required TINYINT(1) NOT NULL DEFAULT 0 COMMENT '渠道已收款但未应用到订单，待对账',
    ADD INDEX idx_payment_reconcile (reconcile_required, id);
