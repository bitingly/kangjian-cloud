package com.kangjian.cloud.product.pkg.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;
import java.util.List;

@Data
@Schema(description = "体检套餐(前端展示用)")
public class PackageVo {

    @Schema(description = "套餐ID", example = "1")
    private Long id;

    @Schema(description = "套餐名称", example = "入职体检套餐 A")
    private String name;

    @Schema(description = "副标题", example = "企业入职基础筛查")
    private String subtitle;

    @Schema(description = "分类名称", example = "入职体检")
    private String category;

    @Schema(description = "分类ID", example = "1")
    private Long categoryId;

    @Schema(description = "售价", example = "299.00")
    private BigDecimal price;

    @Schema(description = "划线价", example = "399.00")
    private BigDecimal originPrice;

    @Schema(description = "封面图URL")
    private String cover;

    @Schema(description = "标签列表", example = "[\"当天出报告\",\"含肝功能\"]")
    private List<String> tags;

    @Schema(description = "套餐描述")
    private String desc;

    @Schema(description = "已售数量", example = "128")
    private Integer sales;

    @Schema(description = "状态 1上架 0下架", example = "1")
    private Integer status;

    /** 套餐包含的检查项:只有详情接口会填,列表接口留空 */
    private List<PackageItemVo> items;
}