package com.kangjian.cloud.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.order.entity.CartEntity;

/**
 * 购物车删除。
 * ★ 购物车用【物理删除】—— oms_cart 没有 deleted 列,
 *   逻辑删除会让 deleted=1 的行继续占住唯一索引 uk_cart_customer_pkg_store。
 * ★ 继承 BaseMapper 拿到 delete(Wrapper),不用写 XML(删除条件用 Wrapper 拼就够了)。
 */
public interface CartDeleteMapper extends BaseMapper<CartEntity> {
}