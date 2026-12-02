package com.kangjian.cloud.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.kangjian.cloud.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/** MIS 端管理员(sys_user) */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_user")
public class SysUser extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String username;
    /** BCrypt 哈希 */
    private String password;
    private String realName;
    private Long deptId;
    private String phone;
    private String email;
    private String avatar;
    /** 1 启用 0 停用 */
    private Integer status;
    private LocalDateTime lastLoginTime;
    private String remark;
}