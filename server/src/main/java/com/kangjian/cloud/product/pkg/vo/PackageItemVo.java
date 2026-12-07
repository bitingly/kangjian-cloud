package com.kangjian.cloud.product.pkg.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 套餐包含的检查项(前端详情页"检查项目"列表) */
@Data
@NoArgsConstructor
@Schema(description = "套餐检查项")
public class PackageItemVo {

    /**
     * pms_item.id。
     *
     * <p>以前没有这个字段:详情页只展示名字,前端点击不需要 id。加了它是因为"项级例外"
     * 必须按 id 匹配(pms_package_item_state.item_id);按名字匹配会在两个组里有同名项时
     * 误删别的项。
     *
     * <p>没有例外数据的套餐不会回填这个字段(见 {@code PackageItemAssembler} 的快路径),
     * 所以对存量套餐的接口输出没有任何变化(application.yml 里 non_null,空字段不序列化)。
     */
    @Schema(description = "检查项 id(仅套餐登记过项级例外时返回)", example = "12")
    private Long itemId;

    @Schema(description = "检查组", example = "血液检查")
    private String groupName;

    @Schema(description = "检查项", example = "谷丙转氨酶")
    private String itemName;

    @Schema(description = "单位", example = "U/L")
    private String unit;

    @Schema(description = "参考范围", example = "7-40")
    private String refRange;

    /**
     * 是否"独占加项"(pms_package_item_state.state = 1)。
     *
     * <p>前端可以据此打上「+ 加项」标记,把"跟组来的"和"本套餐单独加的"区分开。
     * 跟组来的项保持 null(而非 false):non_null 序列化下不产生多余字段,
     * 存量套餐的 JSON 与改造前完全一致。
     */
    @Schema(description = "是否独占加项(state=1 的项为 true,跟随检查组的项不返回)", example = "false")
    private Boolean extra;

    /**
     * 兼容构造器:历史调用方(报告测试、{@code ReportValueFactory} 的用例)用四参构造,
     * 新增 itemId / extra 后保留这个签名,避免为了两个新字段去改一堆无关代码。
     */
    public PackageItemVo(String groupName, String itemName, String unit, String refRange) {
        this.groupName = groupName;
        this.itemName = itemName;
        this.unit = unit;
        this.refRange = refRange;
    }
}
