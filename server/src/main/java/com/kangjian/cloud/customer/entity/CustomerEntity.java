package com.kangjian.cloud.customer.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.kangjian.cloud.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;
import java.time.LocalDateTime;

@TableName("cus_customer")
@EqualsAndHashCode(callSuper = true)
@Data
public class CustomerEntity extends BaseEntity {
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 手机号,唯一索引 uk_customer_phone */
    private String phone;

    /** 密码(手机号登录用不到,给密码登录留的) */
    private String password;

    private String username;
    private String email;
    private String nickname;
    private String avatar;
    private String realName;
    private String idCardMask;

    /** 0 未知 1 男 2 女 */
    private Integer gender;

    private LocalDate birthday;

    /** 会员等级 */
    private Integer level;

    /** 1 正常 0 禁用 */
    private Integer status;

    private LocalDateTime lastLoginTime;
}
