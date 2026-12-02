package com.kangjian.cloud.product.pkg.vo;

import lombok.Data;

/**
 * 只是把 pms_group 的 id + code 取出来。
 * 用途:判断某个组是不是"这个套餐专属生成的"(code 以 PKG{packageId}_G 开头),
 * 判断放在 Java 里做,避免 SQL 里比 code 时踩到 collation 不一致。
 */
@Data
public class GroupCodeVo {

    private Long id;

    private String code;
}
