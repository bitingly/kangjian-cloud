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

    /**
     * 列表页卡片要的"X 个检查组 / Y 个检查项":按 package_id 一次性批量统计。
     * ★ 过滤条件和 selectItemsByPackageId 完全一致,保证卡片数字和详情页对得上
     * ★ 用 GROUP BY 一条 SQL 算完,避免列表每条套餐再查一次(N+1)
     */
    @org.apache.ibatis.annotations.Select("""
            <script>
            SELECT pg.package_id       AS packageId,
                   COUNT(DISTINCT g.id) AS groupCount,
                   COUNT(i.id)         AS itemCount
              FROM pms_package_group pg
              JOIN pms_group g ON g.id = pg.group_id AND g.deleted = 0 AND g.status = 1
              LEFT JOIN pms_item i ON i.group_id = g.id AND i.deleted = 0 AND i.status = 1
             WHERE pg.package_id IN
             <foreach collection="packageIds" item="id" open="(" separator="," close=")">#{id}</foreach>
             GROUP BY pg.package_id
            </script>
            """)
    java.util.List<com.kangjian.cloud.product.pkg.vo.PackageCountVo> selectCountsByPackageIds(
            @org.apache.ibatis.annotations.Param("packageIds") java.util.Collection<Long> packageIds);
}
