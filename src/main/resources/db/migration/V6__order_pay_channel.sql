-- 支付渠道与第三方交易号(接支付宝/微信时用来对账)
ALTER TABLE oms_order ADD COLUMN pay_channel VARCHAR(20) NULL COMMENT '支付渠道:mock/alipay/wx' AFTER pay_status;
ALTER TABLE oms_order ADD COLUMN trade_no VARCHAR(64) NULL COMMENT '支付平台交易号' AFTER pay_channel;