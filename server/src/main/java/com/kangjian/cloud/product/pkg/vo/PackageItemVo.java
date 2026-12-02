package com.kangjian.cloud.product.pkg.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 套餐包含的检查项(前端详情页"检查项目"列表) */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "套餐检查项")
public class PackageItemVo {

    @Schema(description = "检查组", example = "血液检查")
    private String groupName;

    @Schema(description = "检查项", example = "谷丙转氨酶")
    private String itemName;

    @Schema(description = "单位", example = "U/L")
    private String unit;

    @Schema(description = "参考范围", example = "7-40")
    private String refRange;
}