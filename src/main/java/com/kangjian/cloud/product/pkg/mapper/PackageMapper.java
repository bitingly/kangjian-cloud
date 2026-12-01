package com.kangjian.cloud.product.pkg.mapper;


import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;

import java.io.Serializable;
import java.util.List;

public interface PackageMapper extends BaseMapper<PackageEntity> {

    /** 套餐包含的检查项:套餐 → 检查组 → 检查项 两跳 JOIN */
    @org.apache.ibatis.annotations.Select("""
            SELECT g.name  AS group_name,
                   i.name  AS item_name,
                   i.unit  AS unit,
                   i.ref_range AS ref_range
              FROM pms_package_group pg
              JOIN pms_group g ON g.id = pg.group_id AND g.deleted = 0 AND g.status = 1
              JOIN pms_item  i ON i.group_id = g.id AND i.deleted = 0 AND i.status = 1
             WHERE pg.package_id = #{packageId}
             ORDER BY g.sort, i.id
            """)
    java.util.List<com.kangjian.cloud.product.pkg.vo.PackageItemVo> selectItemsByPackageId(
            @org.apache.ibatis.annotations.Param("packageId") Long packageId);
}
