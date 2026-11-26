package com.kangjian.cloud.cart.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.cart.dto.CartAddDTO;
import com.kangjian.cloud.cart.entity.CartEntity;
import com.kangjian.cloud.cart.mapper.CartAddMapper;
import com.kangjian.cloud.cart.vo.CartVO;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.security.UserContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import lombok.extern.slf4j.Slf4j;
@Service
@Slf4j
@RequiredArgsConstructor
public class CartAddService {

    private final CartAddMapper cartAddMapper;
    private final PackageMapper packageMapper;

    /**
     * 加入购物车。
     *
     * 幂等由数据库保证：oms_cart 上有唯一索引 uk_cart_customer_pkg_store，
     * INSERT 撞索引时由 CartMapper.xml 里的 ON DUPLICATE KEY UPDATE 原子累加。
     *
     * 为什么不在 Java 里"先查再改"：
     * 两个并发请求会读到同一个旧值，各自 +1 后写回，结果只加了一份（lost update）。
     * 原子累加交给 MySQL，Java 只负责插入前兜底参数、插入后回查真实结果。
     */
    public CartVO addCart(CartAddDTO cartAddDTO) {
        Long userId = UserContext.getUserId();
        Long packageId = cartAddDTO.getPackageId();

        PackageEntity packageEntity = packageMapper.selectById(packageId);

        if (packageEntity == null) {
            throw new BizException("套餐不存在");
        }
        if (!Integer.valueOf(1).equals(packageEntity.getStatus())) {
            throw new BizException("该套餐已下架");
        }
        log.info("加入购物车套餐: {}", packageEntity);

        // 本次加购数量，前端不传默认 1
        int delta = cartAddDTO.getQuantity() == null ? 1 : cartAddDTO.getQuantity();
        if (delta <= 0) {
            throw new BizException("加购数量必须大于 0");
        }
        log.info("加入购物车数量: {}", delta);

        // 门店兜底成 0（待定门店）。
        Long storeId = cartAddDTO.getStoreId() == null ? 0L : cartAddDTO.getStoreId();

        // 加购前查一下已有多少
        CartEntity exist = cartAddMapper.selectOne(new LambdaQueryWrapper<CartEntity>()
                .eq(CartEntity::getCustomerId, userId)
                .eq(CartEntity::getPackageId, packageId)
                .eq(CartEntity::getStoreId, storeId)
                .last("limit 1"));
        log.info("加入购物车已存在数量: {}", exist);

// ★ 判 null 再取
        int current = (exist == null) ? 0 : exist.getQuantity();

        if (current + delta > 10) {
            throw new BizException("最多购买 10 份,购物车已有 " + current + " 份");
        }
        log.info("加入购物车当前数量: {}", current);


        // ★ 查询和插入必须用同一个值：store_id 为 NULL 时唯一索引不生效，
        //   而且查询条件若按 null 跳过，会命中多行或多门店记录。


        CartEntity cartEntity = new CartEntity();
        cartEntity.setCustomerId(userId);
        cartEntity.setPackageId(packageId);
        cartEntity.setStoreId(storeId);
        cartEntity.setQuantity(delta);
        cartEntity.setChecked(1);

        // INSERT ... ON DUPLICATE KEY UPDATE quantity = quantity + delta
        cartAddMapper.addCart(cartEntity);

        // 回查：唯一索引保证这里只会有 0 或 1 行，
        // 拿到累加后的真实数量、真实主键和真实 store_id。
        CartEntity saved = cartAddMapper.selectOne(new LambdaQueryWrapper<CartEntity>()
                .eq(CartEntity::getCustomerId, userId)
                .eq(CartEntity::getPackageId, packageId)
                .eq(CartEntity::getStoreId, storeId));

        log.info("加入购物车结果: {}", saved != null ? saved : cartEntity);
        return toVo(saved != null ? saved : cartEntity, packageEntity);
    }

    /** 需要单独转 VO 时用（会再查一次套餐表） */
    public CartVO toVo(CartEntity cartEntity) {
        return toVo(cartEntity, packageMapper.selectById(cartEntity.getPackageId()));
    }

    /** 已经拿到套餐时用，避免重复查库 */
    public CartVO toVo(CartEntity cartEntity, PackageEntity packageEntity) {
        return CartVO.builder()
                .id(cartEntity.getId())
                .packageId(cartEntity.getPackageId())
                .name(packageEntity != null ? packageEntity.getName() : null)
                .cover(packageEntity != null ? packageEntity.getCoverUrl() : null)
                .price(packageEntity != null ? packageEntity.getPrice() : null)
                .quantity(cartEntity.getQuantity())
                .selected(cartEntity.getChecked() != null && cartEntity.getChecked() == 1)
                .storeId(cartEntity.getStoreId())
                .available(packageEntity != null && Integer.valueOf(1).equals(packageEntity.getStatus()))
                .build();
    }
}
