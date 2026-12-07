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
     * 套餐检查项(带 id / result_type)—— MIS 端「体检结果录入」用。
     *
     * <p>为什么不复用上面那个:上一个是 C 端详情页的展示模型(只要三个字段),
     * 给它加 itemId/resultType 会让"前端能看到的字段"和"录入需要的字段"混在一起,
     * 以后任一需求变更都要同时影响两端。查询条件完全一致(同一条 JOIN 链、同样的过滤),
     * 只多取三列,不做重复的语义合并。
     */
    @org.apache.ibatis.annotations.Select("""
            SELECT i.id          AS item_id,
                   g.id          AS group_id,
                   g.name        AS group_name,
                   i.name        AS item_name,
                   i.unit        AS unit,
                   i.ref_range   AS ref_range,
                   i.result_type AS result_type,
                   g.sort        AS group_sort,
                   i.sort        AS item_sort
              FROM pms_package_group pg
              JOIN pms_group g ON g.id = pg.group_id AND g.deleted = 0 AND g.status = 1
              JOIN pms_item  i ON i.group_id = g.id AND i.deleted = 0 AND i.status = 1
             WHERE pg.package_id = #{packageId}
             ORDER BY g.sort, g.id, i.sort, i.id
            """)
    java.util.List<com.kangjian.cloud.product.pkg.vo.PackageItemDetailVo> selectItemDetailsByPackageId(
            @org.apache.ibatis.annotations.Param("packageId") Long packageId);

    /**
     * 可复用的检查项库:公共检查组(code 不以 PKG 开头)下的全部有效检查项。
     *
     * <p>管理端编辑套餐结构时从这里挑,选中后把 unit / ref_range / result_type
     * 一起复制进套餐的专属组 —— 否则每加一项都要手填检验参数,单位还容易填错。
     *
     * <p>只取公共组:别的套餐的专属组(code = PKG{id}_G{n})是它自己编辑过的副本,
     * 拿来复用等于把别人的改动抄进来。
     *
     * <p>为什么显式写 COLLATE:pms_group.code 是 utf8mb4_general_ci,
     * 与字面量比较时若连接 collation 不同会报 Illegal mix of collations,
     * 指定列的 collation 最稳(同 selectGroupCodes 的处理)。
     */
    @org.apache.ibatis.annotations.Select("""
            SELECT i.id          AS itemId,
                   i.group_id    AS groupId,
                   g.name        AS groupName,
                   i.name        AS itemName,
                   i.unit        AS unit,
                   i.ref_range   AS refRange,
                   i.result_type AS resultType,
                   g.sort        AS groupSort,
                   i.sort        AS itemSort
              FROM pms_item i
              JOIN pms_group g ON g.id = i.group_id
             WHERE i.deleted = 0 AND i.status = 1
               AND g.deleted = 0 AND g.status = 1
               AND g.code COLLATE utf8mb4_general_ci NOT LIKE 'PKG%'
             ORDER BY g.sort, g.id, i.sort, i.id
            """)
    java.util.List<com.kangjian.cloud.product.pkg.vo.PackageItemDetailVo> selectLibraryItems();

    /**
     * 按 id 批量取检查项(带所属组),项级例外的两条链路用:
     * ① 保存时校验"这个 itemId 存在吗、属于哪个组"(规则 2 / 3);
     * ② 组装时给 state=1 的加项补名字 / 单位 / 参考范围 / 组名。
     *
     * <p>为什么不像 {@code selectItemDetailsByPackageId} 那样带 status 过滤:
     * 校验要说清"这一项为什么不在套餐里",把停用的项过滤掉会让它变成"检查项不存在";
     * 而加项是套餐级的显式决定,不该因为字典里停用就静默消失(要它消失就删掉例外)。
     * 跟随组来的项仍然只取有效项 —— 那条是基准查询自己的 {@code i.status = 1} 决定的。
     *
     * <p>排序交给调用方(加项按组的 sort、项的 sort 落位),这里只保证集合正确。
     */
    @org.apache.ibatis.annotations.Select("""
            <script>
            SELECT i.id        AS item_id,
                   i.group_id  AS group_id,
                   g.name      AS group_name,
                   i.name      AS item_name,
                   i.unit      AS unit,
                   i.ref_range AS ref_range,
                   g.sort      AS group_sort,
                   i.sort      AS item_sort
              FROM pms_item i
              JOIN pms_group g ON g.id = i.group_id AND g.deleted = 0
             WHERE i.deleted = 0
               AND i.id IN
             <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    java.util.List<com.kangjian.cloud.product.pkg.vo.PackageItemDetailVo> selectItemDetailsByIds(
            @org.apache.ibatis.annotations.Param("ids") java.util.Collection<Long> ids);

    /**
     * 列表页卡片要的"X 个检查组 / Y 个检查项":按 package_id 一次性批量统计。
     * 过滤条件和 selectItemsByPackageId 完全一致,保证卡片数字和详情页对得上
     * 用 GROUP BY 一条 SQL 算完,避免列表每条套餐再查一次(N+1)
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

    /* ==================== 写:套餐的检查组 / 检查项结构 ==================== */

    /*
     * 数据模型说明:pms_item 挂在 pms_group 下,组再由 pms_package_group 挂到套餐。
     * 组是共享的(一个"一般检查"可以同时属于多个套餐),所以管理端改某个套餐的结构时
     * 不能去改共享组,否则会把别的套餐一起改掉。
     * 这里给每个套餐生成专属组,code 用 PKG{packageId}_G{n} 标记归属;
     * 保存时先取出该套餐挂的组,筛出专属组按 id 删除,再按提交的结构重建。
     *
     * 为什么不在 SQL 里按 code 前缀匹配:pms_group.code 是 utf8mb4_general_ci,
     * 而 CONCAT('PKG', #{id}, '_G') 按连接默认 collation(0900_ai_ci) 生成,
     * 两者比较会直接报 Illegal mix of collations。改成"Java 里判前缀 + 按 id 删"最稳。
     */

    /** 该套餐当前挂的所有组 id */
    @org.apache.ibatis.annotations.Select("SELECT group_id FROM pms_package_group WHERE package_id = #{packageId}")
    java.util.List<Long> selectPackageGroupIds(@org.apache.ibatis.annotations.Param("packageId") Long packageId);

    /** 批量取组的 code,用来在 Java 里判断哪些是套餐专属组 */
    @org.apache.ibatis.annotations.Select("""
            <script>
            SELECT id, code FROM pms_group
             WHERE id IN
             <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    java.util.List<com.kangjian.cloud.product.pkg.vo.GroupCodeVo> selectGroupCodes(
            @org.apache.ibatis.annotations.Param("ids") java.util.Collection<Long> ids);

    /** 按组 id 批量删检查项 */
    @org.apache.ibatis.annotations.Delete("""
            <script>
            DELETE FROM pms_item WHERE group_id IN
             <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    int deleteItemsByGroupIds(@org.apache.ibatis.annotations.Param("ids") java.util.Collection<Long> ids);

    /** 删掉该套餐与所有组的关联 */
    @org.apache.ibatis.annotations.Delete("DELETE FROM pms_package_group WHERE package_id = #{packageId}")
    int deletePackageGroupLinks(@org.apache.ibatis.annotations.Param("packageId") Long packageId);

    /** 按组 id 批量删组(只传专属组 id,共享组不会进来) */
    @org.apache.ibatis.annotations.Delete("""
            <script>
            DELETE FROM pms_group WHERE id IN
             <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    int deleteGroupsByIds(@org.apache.ibatis.annotations.Param("ids") java.util.Collection<Long> ids);

    @org.apache.ibatis.annotations.Insert("""
            INSERT INTO pms_group (name, code, sort, status)
            VALUES (#{name}, #{code}, #{sort}, 1)
            """)
    int insertGroup(@org.apache.ibatis.annotations.Param("name") String name,
                    @org.apache.ibatis.annotations.Param("code") String code,
                    @org.apache.ibatis.annotations.Param("sort") int sort);

    /** 紧跟 insertGroup 取自增 id;事务内是同一个连接,LAST_INSERT_ID() 才安全 */
    @org.apache.ibatis.annotations.Select("SELECT LAST_INSERT_ID()")
    Long lastInsertId();

    @org.apache.ibatis.annotations.Insert("""
            INSERT INTO pms_item (group_id, name, code, unit, ref_range, result_type, price, sort, status)
            VALUES (#{groupId}, #{name}, #{code}, #{unit}, #{refRange}, #{resultType}, 0.00, #{sort}, 1)
            """)
    int insertItem(@org.apache.ibatis.annotations.Param("groupId") Long groupId,
                   @org.apache.ibatis.annotations.Param("name") String name,
                   @org.apache.ibatis.annotations.Param("code") String code,
                   @org.apache.ibatis.annotations.Param("unit") String unit,
                   @org.apache.ibatis.annotations.Param("refRange") String refRange,
                   @org.apache.ibatis.annotations.Param("resultType") int resultType,
                   @org.apache.ibatis.annotations.Param("sort") int sort);

    @org.apache.ibatis.annotations.Insert("""
            INSERT INTO pms_package_group (package_id, group_id, sub_price, sort)
            VALUES (#{packageId}, #{groupId}, 0.00, #{sort})
            """)
    int insertPackageGroup(@org.apache.ibatis.annotations.Param("packageId") Long packageId,
                           @org.apache.ibatis.annotations.Param("groupId") Long groupId,
                           @org.apache.ibatis.annotations.Param("sort") int sort);
}
