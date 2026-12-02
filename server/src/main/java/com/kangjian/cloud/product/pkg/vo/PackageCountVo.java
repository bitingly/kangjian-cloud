package com.kangjian.cloud.product.pkg.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 套餐的"检查组数 / 检查项数"统计结果(只给列表页批量回填用,不直接返回前端)。
 */
@Data
@Schema(description = "套餐检查组/检查项数量")
public class PackageCountVo {

    @Schema(description = "套餐 id")
    private Long packageId;

    @Schema(description = "检查组数量", example = "3")
    private Integer groupCount;

    @Schema(description = "检查项总数量", example = "18")
    private Integer itemCount;
}
