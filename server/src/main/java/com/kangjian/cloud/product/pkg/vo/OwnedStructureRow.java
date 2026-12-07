package com.kangjian.cloud.product.pkg.vo;

import lombok.Data;

/**
 * 套餐专属检查组结构的扁平行:组 + 项,一次查询搞定。
 *
 * <p>为什么是扁平行而不是"组对象里装 item 列表":
 * 这是 {@code LEFT JOIN} 的原始结果(一组 N 项 = N 行),MyBatis 直接一列对一字段最省心;
 * 分组 / 建索引放在 {@code AdminPackageHandler#saveGroups} 里用 Map 做,
 * 既不用写 {@code <collection>} 嵌套映射,也不会因为项很多而出现 N+1。
 *
 * <p>为什么有两个 deleted:<b>不能只留一个</b>。
 * 查询是 {@code pms_group LEFT JOIN pms_item},组和项各自有 {@code deleted},
 * 一个 {@code deleted} 字段到底是组的还是项的说不清(空组时项的那一列还是 NULL)。
 * 所以显式拆成 {@link #groupDeleted} / {@link #itemDeleted},语义不含糊。
 *
 * <p>为什么要查已逻辑删除的行:{@code pms_group.code} / {@code pms_item.code} 上有唯一键
 * ({@code uk_group_code} / {@code uk_item_code}),逻辑删的行仍然把 code 占着。
 * 同一个位置再次出现时,只有先认出这行、原地"复活"它,才不会被唯一键挡住。
 */
@Data
public class OwnedStructureRow {

    private Long groupId;

    /** 组 code,{@code PKG{packageId}_G{n}} */
    private String groupCode;

    private String groupName;

    private Integer groupSort;

    /** 0 = 未删除;1 = 已逻辑删除(查询含已删行,见类注释) */
    private Integer groupDeleted;

    /** 空组(LEFT JOIN 没配上项)为 null */
    private Long itemId;

    /** 项 code,{@code PKG{packageId}_G{n}_I{m}};历史脏数据可能为 null / 空串 */
    private String itemCode;

    private String itemName;

    private String unit;

    private String refRange;

    /** 1数值 2阴阳性 3文本 4图片 */
    private Integer resultType;

    private Integer itemSort;

    /** 0 = 未删除;1 = 已逻辑删除 */
    private Integer itemDeleted;
}
