package com.kangjian.cloud.order.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 下单请求。
 *
 * ★ 只收"用户的选择":去哪个门店、哪天哪个时段、用哪张券、本次操作的幂等键。
 * ★ 绝不收:商品列表、金额、customerId,用户 id 从 token 取,商品从购物车勾选项取,
 *   金额由后端按套餐实时价计算 —— 前端传的金额一律不可信(F12 可改)。
 */
@Data
@Schema(description = "下单请求")
public class OrderCreateDTO {

    @NotNull(message = "请选择体检门店")
    @Schema(description = "门店 id", example = "1")
    private Long storeId;

    /** 号源 id:选了具体时段才有;号源功能未开通时可为空 */
    @Schema(description = "排期号源 id(可选)", example = "463")
    private Long slotId;

    /** 时段文本,仅记录用途 */
    @Schema(description = "时段文本", example = "07:30-08:30")
    private String timeSlot;

    /** 体检日期 yyyy-MM-dd */
    @Schema(description = "体检日期", example = "2026-11-24")
    private String date;

    /** 优惠券 id:0 或 null 表示不使用 */
    @Schema(description = "优惠券 id(0 表示不用)", example = "10")
    private Long couponId;

    /**
     * ★ 幂等键:前端进入结算页时生成一次,重复点击"提交订单"复用同一个。
     * 后端 oms_order 上有唯一索引 uk_order_customer_idem(customer_id, idempotent_key),
     * 同一个用户用同一个 key 只会产生一笔订单;不同用户之间互不影响(P1-1)。
     */
    @NotBlank(message = "请求无效,请刷新页面后重试")
    @Size(max = 64, message = "幂等键过长")
    @Schema(description = "幂等键", example = "3f2a9c1d8b7e4f60")
    private String idempotentKey;

    @Size(max = 255, message = "备注最多 255 个字")
    @Schema(description = "备注", example = "请安排上午")
    private String remark;
}