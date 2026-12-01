package com.kangjian.cloud.customer.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.kangjian.cloud.common.entity.BaseEntity;
import lombok.Data;

import java.time.LocalDate;

/**
 * 家庭成员(cus_family_member)—— 体检人可以不是下单人(给父母子女买)。
 * ★ 表里有 deleted → 继承 BaseEntity(逻辑删除)
 * ★ 身份证只存脱敏/密文,不存明文
 */
@Data
@TableName("cus_family_member")
public class FamilyMemberEntity extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 归属的下单用户(所有查询都要带它,防越权) */
    private Long customerId;

    private String name;

    /** 与本人关系:父亲/母亲/配偶/子女/其他 */
    private String relation;

    private String idCardCipher;

    private String idCardMask;

    private Integer gender;

    private LocalDate birthday;

    private String phone;

    private String remark;
}