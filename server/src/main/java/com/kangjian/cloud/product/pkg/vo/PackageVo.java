package com.kangjian.cloud.product.pkg.vo;

import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.util.Arrays;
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

    /** 套餐包含的检查项(平铺):只有详情接口会填,列表接口留空 */
    private List<PackageItemVo> items;

    /** 检查项按检查组分组后的三层结构,前端 v-for 用:只有详情接口会填 */
    @Schema(description = "检查项分组(套餐 → 检查组 → 检查项)")
    private List<PackageGroupVo> groups;

    @Schema(description = "检查组数量", example = "3")
    private Integer groupCount;

    @Schema(description = "检查项总数量", example = "18")
    private Integer itemCount;

    /**
     * 实体 → VO:字段改名(originPrice/cover/desc)统一在这里做。
     *
     * <p>列表(page)和详情(缓存回源)共用这一份映射,避免两边各写一份之后字段漂移
     * —— 改了一处忘了另一处,最后变成"列表有价格、详情没价格"这种问题。
     *
     * <p>注意:items / groups / groupCount / itemCount 只有详情才填,这里不碰。
     */
    public static PackageVo from(PackageEntity e, String categoryName) {
        PackageVo vo = new PackageVo();
        vo.setId(e.getId());
        vo.setName(e.getName());
        vo.setSubtitle(e.getSubtitle());
        vo.setCategory(categoryName);
        vo.setCategoryId(e.getCategoryId());
        vo.setPrice(e.getPrice());
        vo.setOriginPrice(e.getOriginalPrice());
        vo.setCover(e.getCoverUrl());
        vo.setTags(e.getTags() == null || e.getTags().isBlank()
                ? List.of()
                : Arrays.stream(e.getTags().split(",")).map(String::trim).toList());
        vo.setDesc(e.getDescription());
        vo.setSales(e.getSales());
        vo.setStatus(e.getStatus());
        return vo;
    }
}