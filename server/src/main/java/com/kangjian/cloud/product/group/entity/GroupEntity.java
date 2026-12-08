package com.kangjian.cloud.product.group.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.kangjian.cloud.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 检查组字典(表 pms_group)。
 *
 * <p><b>本表是纯字典</b>:只由 MIS「检查组」字典页维护,套餐只能引用、不能改内容。
 * 历史上这里还存过「套餐专属组」(code 形如 {@code PKG{packageId}_G{n}}),那是写时复制的
 * 产物,已由 {@code V29__merge_owned_groups.sql} 归并回字典并逻辑删除。
 *
 * <p>code 上有唯一键 {@code uk_group_code},且<b>逻辑删的行仍然占着 code</b> ——
 * 删除后想用同一个 code 重建,必须复用那行(见 AdminGroupHandler 的复活逻辑)。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("pms_group")
public class GroupEntity extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 检查组名称,如"一般检查" */
    private String name;

    /** 编码,如 GENERAL。唯一键;专属组的 code 形如 PKG{id}_G{n},已废弃 */
    private String code;

    /** 排序值,越小越靠前 */
    private Integer sort;

    /** 状态:1 启用 0 停用。停用后 C 端详情不再展示,但套餐的引用关系保留 */
    private Integer status;
}
