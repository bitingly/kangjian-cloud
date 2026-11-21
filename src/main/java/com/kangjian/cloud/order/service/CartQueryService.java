package com.kangjian.cloud.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.order.entity.CartEntity;
import com.kangjian.cloud.order.mapper.CartQueryMapper;
import com.kangjian.cloud.order.vo.CartVO;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.security.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 购物车【查询】服务(读操作)。
 *
 * 为什么和 CartAddService 分开:
 *   写操作(加购)关注"原子性、唯一索引、幂等" —— 一条 upsert + 回查;
 *   读操作(列表)关注"组装、批量查、字段转换" —— 一次查购物车 + 一次批量查套餐。
 *   两者关注点不同,混在一个类里会越来越大,改动时容易互相影响。
 *
 * 归属维度:customer_id(token 里的人),和订单无关(不要有 orderId)。
 *
 * 为什么不查门店:
 *   按"门店在结算页选"的方案,购物车不展示门店(前端表格没有门店列)。
 *   所以这里只查套餐,少一次 SQL;门店校验和选择放到下单接口。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CartQueryService {

    private final CartQueryMapper cartQueryMapper;
    private final PackageMapper packageMapper;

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

        // 批量查套餐:一次 SQL 拿全部,避免 N+1(10 条购物车不该查 10 次套餐表)


    /**
     * Entity -> VO。字段规则严格对齐前端 Cart.vue:
     *   name     套餐名;套餐已删 -> "套餐已下架"
     *   cover    前端当【文本】渲染(44px 方块里显示),所以给套餐名首字,不能给 URL
     *   price    实时价(不存购物车);套餐下架 -> 0
     *   selected 数据库 checked 1/0 -> boolean(前端字段名就是 selected)
     */