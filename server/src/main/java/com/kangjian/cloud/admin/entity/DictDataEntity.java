package com.kangjian.cloud.admin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.kangjian.cloud.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 字典项(sys_dict_data)。只在「字典管理」里做 dataCount 统计与级联删除,不单独出页面。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_dict_data")
public class DictDataEntity extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属字典类型编码 */
    private String dictType;

    /** 显示值 */
    private String label;

    /** 存储值 */
    private String value;

    private Integer sort;

    private String cssClass;

    private Integer status;
}
