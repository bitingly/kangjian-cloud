package com.kangjian.cloud.product.item.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.kangjian.cloud.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/**
 * 检查项字典(表 pms_item)。
 *
 * <p><b>本表是纯字典</b>:只由 MIS「检查组」字典页维护,套餐只能通过所属检查组间接引用,
 * 差异由 {@code pms_package_item_state}(项级例外)表达。历史上存在过的「套餐专属项」
 * (code 形如 {@code PKG{pkgId}_G{n}_I{m}})已由 V29 归并并逻辑删除。
 *
 * <p>code 上有唯一键 {@code uk_item_code},逻辑删的行仍占着 code。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("pms_item")
public class ItemEntity extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属检查组 id(pms_group.id) */
    private Long groupId;

    /** 检查项名称,如"血红蛋白" */
    private String name;

    /** 编码,如 HGB。唯一键 */
    private String code;

    /** 单位,如 g/L */
    private String unit;

    /** 参考范围,如 115-150 */
    private String refRange;

    /** 结果类型:1 数值 2 阴阳性 3 文本 4 图片。报告录入按它决定怎么判异常 */
    private Integer resultType;

    /** 单价(加项计价用) */
    private BigDecimal price;

    /** 组内排序,越小越靠前 */
    private Integer sort;

    /** 状态:1 启用 0 停用 */
    private Integer status;
}
