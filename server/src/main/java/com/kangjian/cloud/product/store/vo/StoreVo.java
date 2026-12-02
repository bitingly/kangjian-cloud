package com.kangjian.cloud.product.store.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 门店(给前端用的形状)。
 * 只放前端真正要的 5 个字段:deptId / longitude / latitude / deleted / createTime 都不对外。
 */
@Data
@Schema(description = "体检门店")
public class StoreVo {

    @Schema(description = "门店ID", example = "1")
    private Long id;

    @Schema(description = "门店名称", example = "美年大健康·中心店")
    private String name;

    @Schema(description = "门店地址", example = "市中心路 88 号")
    private String address;

    @Schema(description = "联系电话", example = "0312-8888001")
    private String phone;

    @Schema(description = "营业时间", example = "07:30-17:00")
    private String businessHours;
}