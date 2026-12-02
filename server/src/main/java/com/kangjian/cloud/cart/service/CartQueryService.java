package com.kangjian.cloud.cart.service;

import com.kangjian.cloud.cart.mapper.CartQueryMapper;
import com.kangjian.cloud.cart.vo.CartVO;
import com.kangjian.cloud.security.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;

/**
 * 购物车查询服务(只读)。
 * <p>
 * 与 CartAddService 分开:写侧关注原子性、唯一索引与幂等,读侧关注组装、批量查与字段转换,
 * 关注点不同,合在一起会互相牵连。
 * <p>
 * 归属维度为 customer_id(token 中的用户),与订单无关。
 * 购物车不展示门店(门店在结算页选择),因此只查套餐,省一次门店查询。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CartQueryService {

    private final CartQueryMapper cartQueryMapper;

    /**
     * 我的购物车(按更新时间倒序:最近加的在最上面)
     */
    public List<CartVO> list() {
        Long customerId = UserContext.getUserId();

        List<CartVO> carts = cartQueryMapper.selectCartWithPackage(customerId);
        if (carts.isEmpty()) {
            return Collections.emptyList();
        }
        return carts;
    }
}
