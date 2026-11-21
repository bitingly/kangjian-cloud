package com.kangjian.cloud.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.order.dto.CartUpdateDTO;
import com.kangjian.cloud.order.entity.CartEntity;
import com.kangjian.cloud.order.mapper.CartUpdateMapper;
import com.kangjian.cloud.security.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** 修改购物车项(数量 / 勾选),部分更新:只改前端传了的字段。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CartUpdateService {

    private final CartUpdateMapper cartUpdateMapper;

    public void update(Long id, CartUpdateDTO dto) {
        Long customerId = UserContext.getUserId();
        if (dto.getQuantity() != null && (dto.getQuantity() < 1 || dto.getQuantity() > 10)) {
            throw new BizException("数量必须为 1 到 10 份");
        }

        CartEntity cartEntity = cartUpdateMapper.selectOne(new LambdaQueryWrapper<CartEntity>()
                .eq(CartEntity::getId, id)
                .eq(CartEntity::getCustomerId, customerId));
        if (cartEntity == null) {
            throw new BizException("购物车项不存在");
        }
        // 1. 先把"要改的字段"算清楚(纯数据换算,不碰数据库)
        Integer newQuantity = (dto.getQuantity() != null) ? dto.getQuantity() : cartEntity.getQuantity();
        Integer newChecked  = (dto.getSelected() != null)
                ? (dto.getSelected() ? 1 : 0)
                : cartEntity.getChecked();

        // 2. 再组装实体(只放主键 + 要改的字段)
        CartEntity upd = new CartEntity();
        upd.setId(id);
        upd.setQuantity(newQuantity);
        upd.setChecked(newChecked);
        cartUpdateMapper.updateById(upd);
        log.info("[购物车] 修改 customer={} cartId={} quantity={} checked={}",
                customerId, id, newQuantity, newChecked);
    }
}