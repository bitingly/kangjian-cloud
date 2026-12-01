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
 * 购物车【查询】服务(读操作)。
 *
 * 为什么和 CartAddService 分开:
 *   写操作(加购)关注"原子性、唯一索引、幂等" —— 一条 upsert + 回查;
 *   读操作(列表)关注"组装、批量查、字段转换" —— 一条 LEFT JOIN 把购物车和套餐一起查出来。
 *   两者关注点不同,混在一个类里会越来越大,改动时容易互相影响。
 *
 * 归属维度:customer_id(token 里的人),和订单无关(不要有 orderId)。
 *
 * 为什么不查门店:
 *   按"门店在结算页选"的方案,购物车不展示门店(前端表格没有门店列)。
 *   所以这里只查套餐,少一次门店查询;门店校验和选择放到下单接口。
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
