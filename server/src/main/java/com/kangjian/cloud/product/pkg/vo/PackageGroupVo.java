package com.kangjian.cloud.product.pkg.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** 套餐详情页"检查项目"的检查组(套餐 → 检查组 → 检查项 三层结构) */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "套餐检查组")
public class PackageGroupVo {

    @Schema(description = "检查组名称", example = "血液检查")
    private String name;

    @Schema(description = "该组下的检查项")
    private List<PackageItemVo> items;
}
