package com.kangjian.cloud.product.pkg.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 套餐对单项的稀疏例外(pms_package_item_state)。
 *
 * <p>一行 = 一条差异。没有行 = 该套餐的这一项跟随它所属的检查组(继承)。
 * 存差异而不存全量,是为了让"改一次检查组,所有引用它的套餐一起变"这件事成立:
 * 全量存下来就是复制,改组时要改 N 个套餐,漏一个就对不上。
 *
 * <p>两个状态见 {@link #STATE_EXCLUDE} / {@link #STATE_INCLUDE}。
 *
 * <p><b>不继承 {@code BaseEntity}</b>:本表没有 {@code deleted} 列。
 * 父类的 {@code @TableLogic} 会让 MyBatis-Plus 给每条 SELECT / UPDATE 自动补
 * {@code deleted = 0},表里没这一列就直接报 Unknown column。
 * 例外的"删除"就是物理删(全量替换),不需要逻辑删除。
 */
@Data
@TableName("pms_package_item_state")
public class PackageItemStateEntity {

    /** 0 = 排除:本套餐不查该项(项仍在组里,引用同一组的其他套餐不受影响) */
    public static final int STATE_EXCLUDE = 0;

    /** 1 = 强制包含:独占加项(该组不在本套餐的引用组里,只给本套餐加这一项) */
    public static final int STATE_INCLUDE = 1;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long packageId;

    private Long itemId;

    /** 0 排除 / 1 加项,见上面两个常量 */
    private Integer state;

    /** 库里有 DEFAULT CURRENT_TIMESTAMP;插入时不写,交给数据库(MP 默认不拼 null 列) */
    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
