-- 购物车里的门店是"可选"的:用户可以先加购物车,结算时再选门店。
-- 原表 store_id 是 NOT NULL,导致加购物车必须带门店,与实际业务不符。
ALTER TABLE oms_cart MODIFY COLUMN store_id BIGINT UNSIGNED NULL COMMENT '门店ID(可选,结算时确定)';