

-- ============================================================
-- 康检云 · 健康体检双系统  V1__init.sql
-- MySQL 8.0.24 / utf8mb4 / InnoDB
--
-- 这里【不能】写 CREATE DATABASE / USE:
--   建库由 docker-compose 的 MYSQL_DATABASE 或手工 CREATE DATABASE 完成,
--   Flyway 只负责往「当前连接的库」里建表。
--   一旦在脚本里 USE 一个固定库名,连到别的库(测试库、改过名的部署)时
--   表会被悄悄建到那个写死的库里,而本库一张表都没有 —— V2 的 INSERT 随即报表不存在。
-- ============================================================

-- ------------------------------------------------------------
-- 一、系统域 sys_
-- ------------------------------------------------------------

CREATE TABLE IF NOT EXISTS `sys_dept` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `parent_id`   BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '父部门',
  `ancestors`   VARCHAR(500)    NOT NULL DEFAULT '' COMMENT '祖级列表 0,1,2',
  `name`        VARCHAR(50)     NOT NULL COMMENT '部门名称',
  `type`        VARCHAR(20)     NOT NULL DEFAULT 'DEPT' COMMENT 'HQ/STORE/DEPT',
  `sort`        INT             NOT NULL DEFAULT 0 COMMENT '排序',
  `leader`      VARCHAR(50)     DEFAULT NULL COMMENT '负责人',
  `phone`       VARCHAR(20)     DEFAULT NULL COMMENT '电话',
  `status`      TINYINT         NOT NULL DEFAULT 1 COMMENT '0停用 1启用',
  `create_by`   BIGINT UNSIGNED DEFAULT NULL,
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by`   BIGINT UNSIGNED DEFAULT NULL,
  `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`     TINYINT         NOT NULL DEFAULT 0 COMMENT '逻辑删除',
  PRIMARY KEY (`id`),
  KEY `idx_dept_parent` (`parent_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='组织机构（总部/门店/科室）';

CREATE TABLE IF NOT EXISTS `sys_user` (
  `id`              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `username`        VARCHAR(50)     NOT NULL COMMENT '登录账号',
  `password`        VARCHAR(100)    NOT NULL COMMENT 'BCrypt 密文',
  `real_name`       VARCHAR(50)     NOT NULL COMMENT '姓名',
  `dept_id`         BIGINT UNSIGNED DEFAULT NULL COMMENT '所属部门/门店',
  `phone`           VARCHAR(20)     DEFAULT NULL,
  `email`           VARCHAR(100)    DEFAULT NULL,
  `avatar`          VARCHAR(255)    DEFAULT NULL,
  `status`          TINYINT         NOT NULL DEFAULT 1 COMMENT '0停用 1启用',
  `last_login_time` DATETIME        DEFAULT NULL,
  `remark`          VARCHAR(255)    DEFAULT NULL,
  `create_by`       BIGINT UNSIGNED DEFAULT NULL,
  `create_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by`       BIGINT UNSIGNED DEFAULT NULL,
  `update_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`         TINYINT         NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_username` (`username`),
  KEY `idx_user_dept` (`dept_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='员工账号';

CREATE TABLE IF NOT EXISTS `sys_role` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `role_code`   VARCHAR(50)     NOT NULL COMMENT '角色编码',
  `role_name`   VARCHAR(50)     NOT NULL COMMENT '角色名称',
  `data_scope`  TINYINT         NOT NULL DEFAULT 1 COMMENT '1全部 2本门店 3本人',
  `sort`        INT             NOT NULL DEFAULT 0,
  `status`      TINYINT         NOT NULL DEFAULT 1,
  `remark`      VARCHAR(255)    DEFAULT NULL,
  `create_by`   BIGINT UNSIGNED DEFAULT NULL,
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by`   BIGINT UNSIGNED DEFAULT NULL,
  `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`     TINYINT         NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_role_code` (`role_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='角色';

CREATE TABLE IF NOT EXISTS `sys_menu` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `parent_id`   BIGINT UNSIGNED NOT NULL DEFAULT 0,
  `name`        VARCHAR(50)     NOT NULL COMMENT '菜单/按钮名称',
  `type`        CHAR(1)         NOT NULL DEFAULT 'F' COMMENT 'M目录 F菜单 B按钮',
  `path`        VARCHAR(200)    DEFAULT NULL COMMENT '路由地址',
  `component`   VARCHAR(255)    DEFAULT NULL COMMENT '组件路径',
  `perms`       VARCHAR(100)    DEFAULT NULL COMMENT '权限标识 product:package:add',
  `icon`        VARCHAR(100)    DEFAULT NULL,
  `sort`        INT             NOT NULL DEFAULT 0,
  `visible`     TINYINT         NOT NULL DEFAULT 1,
  `status`      TINYINT         NOT NULL DEFAULT 1,
  `create_by`   BIGINT UNSIGNED DEFAULT NULL,
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by`   BIGINT UNSIGNED DEFAULT NULL,
  `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`     TINYINT         NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_menu_parent` (`parent_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='菜单与按钮';

CREATE TABLE IF NOT EXISTS `sys_user_role` (
  `id`      BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `role_id` BIGINT UNSIGNED NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_role` (`user_id`,`role_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='用户-角色';

CREATE TABLE IF NOT EXISTS `sys_role_menu` (
  `id`      BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `role_id` BIGINT UNSIGNED NOT NULL,
  `menu_id` BIGINT UNSIGNED NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_role_menu` (`role_id`,`menu_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='角色-菜单';

CREATE TABLE IF NOT EXISTS `sys_role_dept` (
  `id`      BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `role_id` BIGINT UNSIGNED NOT NULL,
  `dept_id` BIGINT UNSIGNED NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_role_dept` (`role_id`,`dept_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='角色数据范围（可见门店）';

CREATE TABLE IF NOT EXISTS `sys_dict_type` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `dict_name`   VARCHAR(100)    NOT NULL COMMENT '字典名称',
  `dict_type`   VARCHAR(100)    NOT NULL COMMENT '字典类型编码',
  `status`      TINYINT         NOT NULL DEFAULT 1,
  `remark`      VARCHAR(255)    DEFAULT NULL,
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`     TINYINT         NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_dict_type` (`dict_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='字典类型';

CREATE TABLE IF NOT EXISTS `sys_dict_data` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `dict_type`   VARCHAR(100)    NOT NULL COMMENT '字典类型编码',
  `label`       VARCHAR(100)    NOT NULL COMMENT '显示值',
  `value`       VARCHAR(100)    NOT NULL COMMENT '存储值',
  `sort`        INT             NOT NULL DEFAULT 0,
  `css_class`   VARCHAR(50)     DEFAULT NULL COMMENT '标签样式 success/warning',
  `status`      TINYINT         NOT NULL DEFAULT 1,
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`     TINYINT         NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_dict_data_type` (`dict_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='字典项';

CREATE TABLE IF NOT EXISTS `sys_oper_log` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `title`          VARCHAR(100)    NOT NULL COMMENT '模块标题',
  `business_type`  TINYINT         NOT NULL DEFAULT 0 COMMENT '0其他 1新增 2修改 3删除 4查询',
  `method`         VARCHAR(200)    DEFAULT NULL COMMENT '方法名',
  `request_method` VARCHAR(10)     DEFAULT NULL,
  `request_uri`    VARCHAR(255)    DEFAULT NULL,
  `oper_id`        BIGINT UNSIGNED DEFAULT NULL,
  `oper_name`      VARCHAR(50)     DEFAULT NULL,
  `dept_name`      VARCHAR(50)     DEFAULT NULL,
  `ip`             VARCHAR(64)     DEFAULT NULL,
  `params`         TEXT            COMMENT '请求参数（脱敏）',
  `status`         TINYINT         NOT NULL DEFAULT 1 COMMENT '0失败 1成功',
  `error_msg`      VARCHAR(2000)   DEFAULT NULL,
  `cost_ms`        INT             DEFAULT NULL,
  `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_oper_time` (`create_time`),
  KEY `idx_oper_id` (`oper_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='操作日志';

CREATE TABLE IF NOT EXISTS `sys_audit_log` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `table_name`  VARCHAR(64)     NOT NULL COMMENT '被审计表',
  `biz_id`      BIGINT UNSIGNED NOT NULL COMMENT '业务主键',
  `biz_no`      VARCHAR(64)     DEFAULT NULL COMMENT '业务编号',
  `field_name`  VARCHAR(64)     NOT NULL COMMENT '变更字段',
  `old_value`   VARCHAR(2000)   DEFAULT NULL,
  `new_value`   VARCHAR(2000)   DEFAULT NULL,
  `oper_id`     BIGINT UNSIGNED DEFAULT NULL,
  `oper_name`   VARCHAR(50)     DEFAULT NULL,
  `oper_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `remark`      VARCHAR(255)    DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_audit_table_biz` (`table_name`,`biz_id`),
  KEY `idx_audit_time` (`oper_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='字段级变更审计';

CREATE TABLE IF NOT EXISTS `sys_file` (
  `id`           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `file_name`    VARCHAR(255)    NOT NULL COMMENT '原始文件名',
  `file_path`    VARCHAR(500)    NOT NULL COMMENT '相对路径',
  `file_size`    BIGINT          NOT NULL DEFAULT 0,
  `content_type` VARCHAR(100)    DEFAULT NULL,
  `biz_type`     VARCHAR(50)     DEFAULT NULL COMMENT 'REPORT/AVATAR/PACKAGE',
  `biz_id`       BIGINT UNSIGNED DEFAULT NULL,
  `md5`          VARCHAR(32)     DEFAULT NULL,
  `create_by`    BIGINT UNSIGNED DEFAULT NULL,
  `create_time`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `deleted`      TINYINT         NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_file_biz` (`biz_type`,`biz_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='文件元信息';

-- ------------------------------------------------------------
-- 二、客户域 cus_
-- ------------------------------------------------------------

CREATE TABLE IF NOT EXISTS `cus_customer` (
  `id`              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `phone`           VARCHAR(20)     NOT NULL COMMENT '手机号',
  `password`        VARCHAR(100)    DEFAULT NULL COMMENT '可空：验证码登录',
  `nickname`        VARCHAR(50)     DEFAULT NULL,
  `avatar`          VARCHAR(255)    DEFAULT NULL,
  `real_name`       VARCHAR(50)     DEFAULT NULL,
  `id_card_hash`    VARCHAR(64)     DEFAULT NULL COMMENT '证件号 hash（精确查询）',
  `id_card_cipher`  VARCHAR(255)    DEFAULT NULL COMMENT '证件号 AES 密文',
  `id_card_mask`    VARCHAR(20)     DEFAULT NULL COMMENT '脱敏展示',
  `gender`          TINYINT         NOT NULL DEFAULT 0 COMMENT '0未知 1男 2女',
  `birthday`        DATE            DEFAULT NULL,
  `tags`            JSON            COMMENT '客户标签数组',
  `level`           TINYINT         NOT NULL DEFAULT 1 COMMENT '1普通 2银卡 3金卡',
  `status`          TINYINT         NOT NULL DEFAULT 1 COMMENT '0禁用 1正常',
  `last_login_time` DATETIME        DEFAULT NULL,
  `remark`          VARCHAR(500)    DEFAULT NULL,
  `create_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`         TINYINT         NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_customer_phone` (`phone`),
  KEY `idx_customer_name` (`real_name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='客户';

CREATE TABLE IF NOT EXISTS `cus_family_member` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `customer_id`    BIGINT UNSIGNED NOT NULL,
  `name`           VARCHAR(50)     NOT NULL,
  `relation`       VARCHAR(20)     NOT NULL COMMENT '本人/配偶/父母/子女',
  `id_card_cipher` VARCHAR(255)    DEFAULT NULL,
  `id_card_mask`   VARCHAR(20)     DEFAULT NULL,
  `gender`         TINYINT         NOT NULL DEFAULT 0,
  `birthday`       DATE            DEFAULT NULL,
  `phone`          VARCHAR(20)     DEFAULT NULL,
  `remark`         VARCHAR(255)    DEFAULT NULL,
  `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`        TINYINT         NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_member_customer` (`customer_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='家庭成员';

CREATE TABLE IF NOT EXISTS `cus_address` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `customer_id` BIGINT UNSIGNED NOT NULL,
  `receiver`    VARCHAR(50)     NOT NULL,
  `phone`       VARCHAR(20)     NOT NULL,
  `province`    VARCHAR(50)     DEFAULT NULL,
  `city`        VARCHAR(50)     DEFAULT NULL,
  `district`    VARCHAR(50)     DEFAULT NULL,
  `detail`      VARCHAR(255)    NOT NULL,
  `is_default`  TINYINT         NOT NULL DEFAULT 0,
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`     TINYINT         NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_address_customer` (`customer_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='收货地址';

CREATE TABLE IF NOT EXISTS `cus_health_profile` (
  `id`              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `customer_id`     BIGINT UNSIGNED NOT NULL,
  `height`          DECIMAL(5,1)    DEFAULT NULL COMMENT 'cm',
  `weight`          DECIMAL(5,1)    DEFAULT NULL COMMENT 'kg',
  `blood_type`      VARCHAR(10)     DEFAULT NULL,
  `allergy`         VARCHAR(500)    DEFAULT NULL,
  `chronic_disease` VARCHAR(500)    DEFAULT NULL,
  `remark`          VARCHAR(500)    DEFAULT NULL,
  `create_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_profile_customer` (`customer_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='健康档案';

-- ------------------------------------------------------------
-- 三、商品域 pms_
-- ------------------------------------------------------------

CREATE TABLE IF NOT EXISTS `pms_category` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `parent_id`   BIGINT UNSIGNED NOT NULL DEFAULT 0,
  `name`        VARCHAR(50)     NOT NULL,
  `sort`        INT             NOT NULL DEFAULT 0,
  `icon`        VARCHAR(255)    DEFAULT NULL,
  `status`      TINYINT         NOT NULL DEFAULT 1,
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`     TINYINT         NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_category_parent` (`parent_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='套餐分类';

CREATE TABLE IF NOT EXISTS `pms_package` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `category_id`    BIGINT UNSIGNED NOT NULL,
  `name`           VARCHAR(100)    NOT NULL COMMENT '套餐名称',
  `subtitle`       VARCHAR(200)    DEFAULT NULL,
  `cover_url`      VARCHAR(255)    DEFAULT NULL,
  `price`          DECIMAL(10,2)   NOT NULL DEFAULT 0.00 COMMENT '建议零售价',
  `original_price` DECIMAL(10,2)   NOT NULL DEFAULT 0.00 COMMENT '划线价',
  `description`    TEXT            COMMENT '图文介绍',
  `tags`           VARCHAR(255)    DEFAULT NULL COMMENT '逗号分隔标签',
  `sales`          INT             NOT NULL DEFAULT 0 COMMENT '已售',
  `status`         TINYINT         NOT NULL DEFAULT 1 COMMENT '0下架 1上架',
  `sort`           INT             NOT NULL DEFAULT 0,
  `create_by`      BIGINT UNSIGNED DEFAULT NULL,
  `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by`      BIGINT UNSIGNED DEFAULT NULL,
  `update_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`        TINYINT         NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_pkg_category` (`category_id`),
  KEY `idx_pkg_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='体检套餐';

CREATE TABLE IF NOT EXISTS `pms_group` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `name`        VARCHAR(50)     NOT NULL COMMENT '检查组名称',
  `code`        VARCHAR(50)     NOT NULL COMMENT '编码',
  `sort`        INT             NOT NULL DEFAULT 0,
  `status`      TINYINT         NOT NULL DEFAULT 1,
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`     TINYINT         NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_group_code` (`code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='检查组';

CREATE TABLE IF NOT EXISTS `pms_item` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `group_id`    BIGINT UNSIGNED NOT NULL,
  `name`        VARCHAR(100)    NOT NULL COMMENT '检查项名称',
  `code`        VARCHAR(50)     NOT NULL COMMENT '编码',
  `unit`        VARCHAR(20)     DEFAULT NULL COMMENT '单位',
  `ref_range`   VARCHAR(100)    DEFAULT NULL COMMENT '参考值范围',
  `result_type` TINYINT         NOT NULL DEFAULT 1 COMMENT '1数值 2阴阳性 3文本 4图片',
  `price`       DECIMAL(10,2)   NOT NULL DEFAULT 0.00 COMMENT '单价格（加项用）',
  `sort`        INT             NOT NULL DEFAULT 0,
  `status`      TINYINT         NOT NULL DEFAULT 1,
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`     TINYINT         NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_item_code` (`code`),
  KEY `idx_item_group` (`group_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='检查项';

CREATE TABLE IF NOT EXISTS `pms_package_group` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `package_id`  BIGINT UNSIGNED NOT NULL,
  `group_id`    BIGINT UNSIGNED NOT NULL,
  `sub_price`   DECIMAL(10,2)   NOT NULL DEFAULT 0.00 COMMENT '组价（加项算价基准）',
  `sort`        INT             NOT NULL DEFAULT 0,
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_pkg_group` (`package_id`,`group_id`),
  KEY `idx_pkgroup_group` (`group_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='套餐-检查组';

CREATE TABLE IF NOT EXISTS `pms_store` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `dept_id`        BIGINT UNSIGNED NOT NULL COMMENT '对应 sys_dept',
  `name`           VARCHAR(100)    NOT NULL COMMENT '门店名称',
  `address`        VARCHAR(255)    DEFAULT NULL,
  `phone`          VARCHAR(20)     DEFAULT NULL,
  `business_hours` VARCHAR(100)    DEFAULT NULL COMMENT '08:00-17:00',
  `longitude`      DECIMAL(10,6)   DEFAULT NULL,
  `latitude`       DECIMAL(10,6)   DEFAULT NULL,
  `status`         TINYINT         NOT NULL DEFAULT 1,
  `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`        TINYINT         NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_store_dept` (`dept_id`),
  KEY `idx_store_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='门店业务信息';

CREATE TABLE IF NOT EXISTS `pms_store_package` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `store_id`    BIGINT UNSIGNED NOT NULL,
  `package_id`  BIGINT UNSIGNED NOT NULL,
  `price`       DECIMAL(10,2)   NOT NULL COMMENT '门店价',
  `status`      TINYINT         NOT NULL DEFAULT 1 COMMENT '0门店不售 1在售',
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_store_pkg` (`store_id`,`package_id`),
  KEY `idx_sp_package` (`package_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='门店可售套餐';

CREATE TABLE IF NOT EXISTS `pms_schedule` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `store_id`    BIGINT UNSIGNED NOT NULL,
  `package_id`  BIGINT UNSIGNED NOT NULL,
  `exam_date`   DATE            NOT NULL COMMENT '体检日期',
  `time_slot`   TINYINT         NOT NULL COMMENT '0上午 1下午',
  `capacity`    INT             NOT NULL DEFAULT 0 COMMENT '容量',
  `booked`      INT             NOT NULL DEFAULT 0 COMMENT '已约',
  `version`     INT             NOT NULL DEFAULT 0 COMMENT '乐观锁',
  `status`      TINYINT         NOT NULL DEFAULT 1 COMMENT '0停诊 1正常',
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_schedule_store_pkg_date_slot` (`store_id`,`package_id`,`exam_date`,`time_slot`),
  KEY `idx_schedule_date` (`exam_date`),
  KEY `idx_schedule_store_date` (`store_id`,`exam_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='排期号源';

-- ------------------------------------------------------------
-- 四、交易域 oms_
-- ------------------------------------------------------------

CREATE TABLE IF NOT EXISTS `oms_cart` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `customer_id` BIGINT UNSIGNED NOT NULL,
  `package_id`  BIGINT UNSIGNED NOT NULL,
  `store_id`    BIGINT UNSIGNED NOT NULL,
  `quantity`    INT             NOT NULL DEFAULT 1,
  `checked`     TINYINT         NOT NULL DEFAULT 1 COMMENT '是否选中',
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_cart_customer` (`customer_id`),
  UNIQUE KEY `uk_cart_customer_pkg_store` (`customer_id`,`package_id`,`store_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='购物车';

CREATE TABLE IF NOT EXISTS `oms_order` (
  `id`              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `order_no`        VARCHAR(32)     NOT NULL COMMENT '订单号 KJ20261027000001',
  `customer_id`     BIGINT UNSIGNED NOT NULL,
  `store_id`        BIGINT UNSIGNED NOT NULL,
  `total_amount`    DECIMAL(10,2)   NOT NULL DEFAULT 0.00 COMMENT '原价合计',
  `discount_amount` DECIMAL(10,2)   NOT NULL DEFAULT 0.00 COMMENT '优惠合计',
  `pay_amount`      DECIMAL(10,2)   NOT NULL DEFAULT 0.00 COMMENT '应付',
  `coupon_id`       BIGINT UNSIGNED DEFAULT NULL,
  `status`          TINYINT         NOT NULL DEFAULT 0 COMMENT '0待支付 1已支付待约号 2已预约待体检 3已完成 4已取消 5退款中',
  `pay_status`      TINYINT         NOT NULL DEFAULT 0 COMMENT '0待支付 1成功 2已退款',
  `pay_time`        DATETIME        DEFAULT NULL,
  `expire_time`     DATETIME        DEFAULT NULL COMMENT '支付超时时间',
  `cancel_reason`   VARCHAR(255)    DEFAULT NULL,
  `remark`          VARCHAR(255)    DEFAULT NULL,
  `idempotent_key`  VARCHAR(64)     DEFAULT NULL COMMENT '幂等键',
  `create_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`         TINYINT         NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order_no` (`order_no`),
  UNIQUE KEY `uk_order_idem` (`idempotent_key`),
  KEY `idx_order_customer_status` (`customer_id`,`status`),
  KEY `idx_order_create_time` (`create_time`),
  KEY `idx_order_expire` (`status`,`expire_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='订单';

CREATE TABLE IF NOT EXISTS `oms_order_item` (
  `id`           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `order_id`     BIGINT UNSIGNED NOT NULL,
  `package_id`   BIGINT UNSIGNED NOT NULL,
  `package_name` VARCHAR(100)    NOT NULL COMMENT '冗余名称（配合快照）',
  `store_id`     BIGINT UNSIGNED NOT NULL,
  `sub_price`    DECIMAL(10,2)   NOT NULL DEFAULT 0.00 COMMENT '单价',
  `quantity`     INT             NOT NULL DEFAULT 1,
  `amount`       DECIMAL(10,2)   NOT NULL DEFAULT 0.00,
  `create_time`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_item_order` (`order_id`),
  KEY `idx_item_package` (`package_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='订单明细';

CREATE TABLE IF NOT EXISTS `oms_order_snapshot` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `order_id`       BIGINT UNSIGNED NOT NULL,
  `snapshot_type`  TINYINT         NOT NULL DEFAULT 1 COMMENT '1整单 2单套餐',
  `content`        JSON            NOT NULL COMMENT '套餐/检查组/检查项/价格/门店/规则命中',
  `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_snapshot_order_type` (`order_id`,`snapshot_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='订单快照';

CREATE TABLE IF NOT EXISTS `oms_payment` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `pay_no`      VARCHAR(32)     NOT NULL COMMENT '支付单号',
  `order_id`    BIGINT UNSIGNED NOT NULL,
  `order_no`    VARCHAR(32)     NOT NULL,
  `channel`     VARCHAR(20)     NOT NULL DEFAULT 'MOCK',
  `amount`      DECIMAL(10,2)   NOT NULL,
  `status`      TINYINT         NOT NULL DEFAULT 0 COMMENT '0待支付 1成功 2已退款',
  `trade_no`    VARCHAR(64)     DEFAULT NULL COMMENT '网关交易号（幂等键）',
  `notify_time` DATETIME        DEFAULT NULL,
  `raw_notify`  TEXT            COMMENT '原始回调报文',
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_pay_no` (`pay_no`),
  UNIQUE KEY `uk_pay_trade_no` (`trade_no`),
  KEY `idx_pay_order` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='支付流水';

CREATE TABLE IF NOT EXISTS `oms_refund` (
  `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `refund_no`     VARCHAR(32)     NOT NULL,
  `order_id`      BIGINT UNSIGNED NOT NULL,
  `pay_id`        BIGINT UNSIGNED DEFAULT NULL,
  `amount`        DECIMAL(10,2)   NOT NULL,
  `reason`        VARCHAR(255)    DEFAULT NULL,
  `status`        TINYINT         NOT NULL DEFAULT 0 COMMENT '0待审核 1已通过 2已驳回 3已退款',
  `audit_by`      BIGINT UNSIGNED DEFAULT NULL,
  `audit_time`    DATETIME        DEFAULT NULL,
  `audit_remark`  VARCHAR(255)    DEFAULT NULL,
  `refund_time`   DATETIME        DEFAULT NULL,
  `trade_no`      VARCHAR(64)     DEFAULT NULL COMMENT '退款网关流水',
  `create_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_refund_no` (`refund_no`),
  KEY `idx_refund_order` (`order_id`),
  KEY `idx_refund_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='退款单';

-- ------------------------------------------------------------
-- 五、体检域 app_
-- ------------------------------------------------------------

CREATE TABLE IF NOT EXISTS `app_appointment` (
  `id`                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `appt_no`             VARCHAR(32)     NOT NULL COMMENT '预约单号',
  `order_id`            BIGINT UNSIGNED NOT NULL,
  `order_item_id`       BIGINT UNSIGNED NOT NULL COMMENT '一单一约',
  `customer_id`         BIGINT UNSIGNED NOT NULL COMMENT '下单人',
  `member_id`           BIGINT UNSIGNED DEFAULT NULL COMMENT '体检人（家庭成员）',
  `member_name`         VARCHAR(50)     NOT NULL COMMENT '体检人姓名',
  `member_id_card_mask` VARCHAR(20)     DEFAULT NULL,
  `store_id`            BIGINT UNSIGNED NOT NULL,
  `package_id`          BIGINT UNSIGNED NOT NULL,
  `schedule_id`         BIGINT UNSIGNED NOT NULL,
  `exam_date`           DATE            NOT NULL,
  `time_slot`           TINYINT         NOT NULL COMMENT '0上午 1下午',
  `status`              TINYINT         NOT NULL DEFAULT 0 COMMENT '0待体检 1已完成 2已取消 3已改约',
  `cancel_reason`       VARCHAR(255)    DEFAULT NULL,
  `idempotent_key`      VARCHAR(64)     DEFAULT NULL,
  `create_time`         DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`         DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`             TINYINT         NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_appt_no` (`appt_no`),
  UNIQUE KEY `uk_appt_order_item` (`order_item_id`),
  UNIQUE KEY `uk_appt_idem` (`idempotent_key`),
  KEY `idx_appt_schedule` (`schedule_id`),
  KEY `idx_appt_customer_status` (`customer_id`,`status`),
  KEY `idx_appt_date_store` (`exam_date`,`store_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='预约单';

CREATE TABLE IF NOT EXISTS `app_checkin` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `appointment_id` BIGINT UNSIGNED NOT NULL,
  `checkin_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `checkin_type`   TINYINT         NOT NULL DEFAULT 1 COMMENT '1扫码 2手机号 3手工',
  `queue_no`       VARCHAR(20)     DEFAULT NULL COMMENT '排队号 A012',
  `oper_id`        BIGINT UNSIGNED DEFAULT NULL COMMENT '接待员',
  `remark`         VARCHAR(255)    DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_checkin_appt` (`appointment_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='到店签到';

CREATE TABLE IF NOT EXISTS `app_queue` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `store_id`       BIGINT UNSIGNED NOT NULL,
  `queue_date`     DATE            NOT NULL,
  `seq_no`         INT             NOT NULL COMMENT '当日序号',
  `appointment_id` BIGINT UNSIGNED NOT NULL,
  `customer_name`  VARCHAR(50)     NOT NULL,
  `priority`       TINYINT         NOT NULL DEFAULT 0 COMMENT '0普通 1老人 2VIP',
  `status`         TINYINT         NOT NULL DEFAULT 0 COMMENT '0等待 1叫号中 2已体检 3过号',
  `call_time`      DATETIME        DEFAULT NULL,
  `counter_no`     VARCHAR(20)     DEFAULT NULL COMMENT '台位',
  `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_queue_store_date_seq` (`store_id`,`queue_date`,`seq_no`),
  KEY `idx_queue_store_status` (`store_id`,`queue_date`,`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='排队叫号';

CREATE TABLE IF NOT EXISTS `app_exam_record` (
  `id`                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `appointment_id`      BIGINT UNSIGNED NOT NULL,
  `member_name`         VARCHAR(50)     NOT NULL,
  `member_id_card_mask` VARCHAR(20)     DEFAULT NULL,
  `doctor_id`           BIGINT UNSIGNED DEFAULT NULL COMMENT '责任医生',
  `status`              TINYINT         NOT NULL DEFAULT 0 COMMENT '0未开始 1录入中 2待审核 3已审核',
  `abnormal_count`      INT             NOT NULL DEFAULT 0 COMMENT '异常项数',
  `submit_time`         DATETIME        DEFAULT NULL,
  `audit_time`          DATETIME        DEFAULT NULL,
  `audit_by`            BIGINT UNSIGNED DEFAULT NULL,
  `create_time`         DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`         DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_exam_appt` (`appointment_id`),
  KEY `idx_exam_status` (`status`),
  KEY `idx_exam_doctor` (`doctor_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='体检记录';

CREATE TABLE IF NOT EXISTS `app_report` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `report_no`      VARCHAR(32)     NOT NULL,
  `exam_record_id` BIGINT UNSIGNED NOT NULL,
  `customer_id`    BIGINT UNSIGNED NOT NULL,
  `appointment_id` BIGINT UNSIGNED NOT NULL,
  `status`         TINYINT         NOT NULL DEFAULT 0 COMMENT '0待生成 1生成中 2成功 3失败',
  `file_id`        BIGINT UNSIGNED DEFAULT NULL COMMENT 'sys_file.id',
  `generated_time` DATETIME        DEFAULT NULL,
  `retry_count`    INT             NOT NULL DEFAULT 0,
  `error_msg`      VARCHAR(500)    DEFAULT NULL,
  `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_report_no` (`report_no`),
  UNIQUE KEY `uk_report_exam` (`exam_record_id`),
  KEY `idx_report_customer` (`customer_id`),
  KEY `idx_report_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='体检报告';

CREATE TABLE IF NOT EXISTS `app_report_item` (
  `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `report_id`     BIGINT UNSIGNED NOT NULL,
  `group_name`    VARCHAR(100)    NOT NULL COMMENT '检查组名称（快照）',
  `item_name`     VARCHAR(100)    NOT NULL COMMENT '检查项名称（快照）',
  `result_value`  VARCHAR(255)    DEFAULT NULL COMMENT '结果值',
  `unit`          VARCHAR(20)     DEFAULT NULL,
  `ref_range`     VARCHAR(100)    DEFAULT NULL,
  `abnormal_flag` TINYINT         NOT NULL DEFAULT 0 COMMENT '0正常 1偏高 2偏低 3阳性',
  `doctor_advice` VARCHAR(500)    DEFAULT NULL,
  `sort`          INT             NOT NULL DEFAULT 0,
  `create_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_report_item_report` (`report_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='报告明细';

-- ------------------------------------------------------------
-- 六、营销域 mkt_
-- ------------------------------------------------------------

CREATE TABLE IF NOT EXISTS `mkt_activity` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `name`        VARCHAR(100)    NOT NULL,
  `type`        TINYINT         NOT NULL DEFAULT 1 COMMENT '1满减 2折扣 3时段特惠',
  `rule_id`     BIGINT UNSIGNED DEFAULT NULL COMMENT '关联 mkt_rule',
  `store_ids`   JSON            COMMENT '适用门店，空=全部',
  `start_time`  DATETIME        NOT NULL,
  `end_time`    DATETIME        NOT NULL,
  `status`      TINYINT         NOT NULL DEFAULT 1,
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_activity_time` (`start_time`,`end_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='活动';

CREATE TABLE IF NOT EXISTS `mkt_coupon` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `name`        VARCHAR(100)    NOT NULL,
  `type`        TINYINT         NOT NULL DEFAULT 1 COMMENT '1满减 2折扣',
  `threshold`   DECIMAL(10,2)   NOT NULL DEFAULT 0.00 COMMENT '门槛',
  `amount`      DECIMAL(10,2)   NOT NULL DEFAULT 0.00 COMMENT '满减金额',
  `discount`    DECIMAL(4,2)    DEFAULT NULL COMMENT '折扣 0.90',
  `total`       INT             NOT NULL DEFAULT 0 COMMENT '发行量',
  `received`    INT             NOT NULL DEFAULT 0 COMMENT '已领',
  `per_limit`   INT             NOT NULL DEFAULT 1 COMMENT '每人限领',
  `start_time`  DATETIME        NOT NULL,
  `end_time`    DATETIME        NOT NULL,
  `status`      TINYINT         NOT NULL DEFAULT 1,
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_coupon_time` (`start_time`,`end_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='优惠券模板';

CREATE TABLE IF NOT EXISTS `mkt_coupon_user` (
  `id`           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `coupon_id`    BIGINT UNSIGNED NOT NULL,
  `customer_id`  BIGINT UNSIGNED NOT NULL,
  `seq_no`       INT             NOT NULL DEFAULT 1 COMMENT '第几张（配合 per_limit）',
  `status`       TINYINT         NOT NULL DEFAULT 0 COMMENT '0未用 1已用 2过期 3锁定',
  `order_id`     BIGINT UNSIGNED DEFAULT NULL,
  `used_time`    DATETIME        DEFAULT NULL,
  `expire_time`  DATETIME        NOT NULL,
  `create_time`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_coupon_customer_seq` (`coupon_id`,`customer_id`,`seq_no`),
  KEY `idx_cu_customer_status` (`customer_id`,`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='用户领券';

CREATE TABLE IF NOT EXISTS `mkt_rule` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `rule_code`   VARCHAR(50)     NOT NULL COMMENT '规则编码',
  `rule_name`   VARCHAR(100)    NOT NULL,
  `script`      TEXT            NOT NULL COMMENT 'QLExpress 脚本',
  `priority`    INT             NOT NULL DEFAULT 100 COMMENT '越小越先执行',
  `scope`       TINYINT         NOT NULL DEFAULT 1 COMMENT '1全局 2门店 3套餐',
  `scope_value` VARCHAR(100)    DEFAULT NULL COMMENT '门店ID/套餐ID',
  `start_time`  DATETIME        DEFAULT NULL,
  `end_time`    DATETIME        DEFAULT NULL,
  `status`      TINYINT         NOT NULL DEFAULT 1,
  `remark`      VARCHAR(255)    DEFAULT NULL,
  `create_by`   BIGINT UNSIGNED DEFAULT NULL,
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by`   BIGINT UNSIGNED DEFAULT NULL,
  `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`     TINYINT         NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_rule_code` (`rule_code`),
  KEY `idx_rule_priority` (`priority`),
  KEY `idx_rule_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='定价规则（QLExpress）';
