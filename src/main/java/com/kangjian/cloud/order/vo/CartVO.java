package com.kangjian.cloud.order.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

/** 购物车项(VO — 字段对齐前端 Cart.vue / store/cart.js) */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "购物车项")
@Repository
public class CartVO {

    private Long id;
    private Long packageId;
    private String name;
    private String cover;
    private BigDecimal price;
    private Integer quantity;
    /** 是否勾选(数据库 checked 1/0 转 true/false) */
    private Boolean selected;
    private Long storeId;
    private String storeName;
    private Boolean available;
}