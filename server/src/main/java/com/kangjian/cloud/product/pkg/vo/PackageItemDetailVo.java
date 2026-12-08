package com.kangjian.cloud.product.pkg.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 套餐检查项(带 id 与结果类型)。
 *
 * <p>与 {@link PackageItemVo} 的区别:那个是给 C 端详情页展示用的,只有名字和参考值;
 * 这个多带 {@code itemId / groupId / resultType},是 MIS 端「体检结果录入」需要的 ——
 * 录入要能把医生填的结果回写到 pms_item 对应的那一行,并且按结果类型决定怎么判异常。
 */
@Data
@Schema(description = "套餐检查项(录入用)")
public class PackageItemDetailVo {

    @Schema(description = "检查项 id(pms_item.id)")
    private Long itemId;

    @Schema(description = "检查组 id")
    private Long groupId;

    @Schema(description = "检查组名称", example = "血常规")
    private String groupName;

    @Schema(description = "检查项名称", example = "白细胞计数")
    private String itemName;

    @Schema(description = "单位", example = "×10⁹/L")
    private String unit;

    @Schema(description = "参考范围", example = "4.0-10.0")
    private String refRange;

    @Schema(description = "1数值 2阴阳性 3文本 4图片")
    private Integer resultType;

    @Schema(description = "检查组排序")
    private Integer groupSort;

    @Schema(description = "项内排序")
    private Integer itemSort;

    /* ---- 以下四个字段只给 MIS 编辑页 / 字典页用,C 端查询不投影它们 ---- */

    @Schema(description = "检查组编码")
    private String groupCode;

    @Schema(description = "检查组状态:1启用 0停用")
    private Integer groupStatus;

    @Schema(description = "检查项状态:1启用 0停用")
    private Integer itemStatus;

    @Schema(description = "检查项单价(加项计价用)")
    private java.math.BigDecimal price;
}
