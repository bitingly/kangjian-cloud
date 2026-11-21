package com.kangjian.cloud.product.category.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 套餐分类(给前端用的形状)。
 * 现在是扁平结构:业务上只有一级分类(入职/女性/中老年/青少年)。
 * parentId 留着,将来真要加二级分类时,前端可以自己按它组装成树。
 */
@Data
@Schema(description = "套餐分类")
public class CategoryVo {

    @Schema(description = "分类ID", example = "1")
    private Long id;

    @Schema(description = "父分类ID,0 表示顶级", example = "0")
    private Long parentId;

    @Schema(description = "分类名称", example = "入职体检")
    private String name;

    @Schema(description = "排序值,越小越靠前", example = "1")
    private Integer sort;

    @Schema(description = "图标")
    private String icon;

    @Schema(description = "状态 1上架 0下架", example = "1")
    private Integer status;
}