package com.kangjian.cloud.product.pkg.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.product.pkg.entity.PackageItemStateEntity;

import java.util.Collection;
import java.util.List;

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

    /**
     * 清掉指向这些检查项的例外行。
     *
     * <p>用途:保存套餐结构时,被逻辑删除的项(单独删掉的项 / 整组删掉的项)不会再出现在
     * 任何读路径里,留着它们的例外就是悬空行 —— 既占着唯一键,又会让"例外条数"虚高。
     * 在删项的同一次事务里按 item_id 批量清掉。
     *
     * <p>不按 package_id 过滤:item_id 已经唯一属于某一个组,而该组只属于这个套餐;
     * 万一有别的套餐把这一项登记成加项(state=1),那行也一起清掉 —— 项都没了,加项没有意义。
     */
    @org.apache.ibatis.annotations.Delete("""
            <script>
            DELETE FROM pms_package_item_state WHERE item_id IN
             <foreach collection="itemIds" item="itemId" open="(" separator="," close=")">#{itemId}</foreach>
            </script>
            """)
    int deleteByItemIds(@org.apache.ibatis.annotations.Param("itemIds") Collection<Long> itemIds);

    /**
     * 这些套餐里哪些登记过项级例外(用于把计数切成"合并口径")。
     *
     * <p>只回 package_id、只查这一张表:DISTINCT 之后最多几条,列表页拿它判断
     * "哪些套餐要回源明细"——绝大多数套餐一行都没有,所以聚合 SQL 的热路径不变,
     * 只有登记过例外的少数套餐才多查 {@code selectItemsByPackageId} + assembler。
     *
     * <p>不在这里 JOIN 项 / 组:计数口径必须与 C 端详情同一条合并逻辑
     * ({@code PackageItemAssembler}),SQL 里再实现一遍规则必然会漂移。
     */
    @org.apache.ibatis.annotations.Select("""
            <script>
            SELECT DISTINCT package_id FROM pms_package_item_state WHERE package_id IN
            <foreach collection="packageIds" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    List<Long> selectPackageIdsWithStates(
            @org.apache.ibatis.annotations.Param("packageIds") Collection<Long> packageIds);
}
