package com.kangjian.cloud.product.pkg.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.product.pkg.entity.PackageItemStateEntity;

/**
 * 套餐项级例外(pms_package_item_state)。
 *
 * <p>只做单表读写,够用即可:合并逻辑(基准项 + 例外 → 套餐实际包含的项)不放在 SQL 里,
 * 放在 {@code PackageItemAssembler},这样排除 / 加项的顺序规则能被单测直接覆盖,
 * 也不用为了一个 LEFT JOIN 去改 C 端详情那条已经稳定的多表查询。
 *
 * <p>包名必须以 {@code .mapper} 结尾:项目 {@code @MapperScan("com.kangjian.cloud.**.mapper")}
 * 只扫这些包,放到别处启动时就是 "No qualifying bean of type ...Mapper"。
 */
public interface PackageItemStateMapper extends BaseMapper<PackageItemStateEntity> {
}
