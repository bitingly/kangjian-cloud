package com.kangjian.cloud.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.order.entity.CartEntity;
import com.kangjian.cloud.order.mapper.CartDeleteMapper;
import com.kangjian.cloud.security.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** 删除购物车项(物理删除)。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CartDeleteService {

    private final CartDeleteMapper cartDeleteMapper;

    /**
     * 删除一项。
     * ★ WHERE 必须同时带 id 和 customer_id:
     *   只按 id 删 -> 只要知道 id 就能删别人的购物车(IDOR 越权)。
     * ★ 不用"先查再删":delete 返回影响行数,0 行就说明不存在或不是你的,
     *   一次 SQL 完成,还能区分"真的没删掉"。
     */
    public void remove(Long id) {
        Long customerId = UserContext.getUserId();

        int rows = cartDeleteMapper.delete(new LambdaQueryWrapper<CartEntity>()
                .eq(CartEntity::getId, id)
                .eq(CartEntity::getCustomerId, customerId));

        if (rows == 0) {
            // ★ 提示语用"不存在",不要用"无权限" —— 否则等于告诉别人"这个 id 存在但不是你的"
            throw new BizException("购物车项不存在");
        }
        log.info("[购物车] 删除 customer={} cartId={}", customerId, id);
    }
}