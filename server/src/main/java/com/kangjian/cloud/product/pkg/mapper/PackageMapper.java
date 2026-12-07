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

    /* ==================== 写:专属结构按 code 增量 diff ==================== */

    /*
     * 上面那套"先删后建"(deleteItemsByGroupIds / deleteGroupsByIds / deletePackageGroupLinks)保留不动,
     * 但 AdminPackageHandler 不再调用它:
     * 整体重建会让 pms_item.id 每次保存都变,指向 item_id 的 pms_package_item_state 随之失效。
     * 新的保存流程只做"按 code 对齐 + 原地更新 + 缺的插 + 多的逻辑删",
     * 并且只删"本次真的被删掉的专属组"的关联(共享组的关联一行不动)。
     *
     * code 上有唯一键,逻辑删的行仍占着 code,所以查询必须把已删行也带回来:
     * 同一位置再次出现时复用那行(update* 里 deleted = 0 就是复活它),否则 INSERT 会撞唯一键。
     */

    /**
     * 一次取回本套餐的专属组(code 以 {@code PKG{packageId}_G} 开头)及其下全部项。
     *
     * <p>返回的是 {@code LEFT JOIN} 的扁平行,含<b>已逻辑删除</b>的组和项(理由见类注释)。
     * 不看 {@code pms_package_group}:被逻辑删的组不会再保留关联,但下次同位置加回来时
     * 还要按 code 找回它,所以过滤条件只能是 code 前缀。
     *
     * <p>collation / 转义都写死,不依赖连接默认值:
     * {@code pms_group.code} 是 {@code utf8mb4_general_ci},与 JDBC 参数默认 collation 比较时
     * 可能报 Illegal mix of collations;{@code _} 又是 LIKE 的单字符通配符,
     * 不转义的话 {@code PKG1_G%} 会连 {@code PKG1xG...} 一起匹配。这里用 '!' 作 ESCAPE。
     *
     * @param packageId   套餐 id(归属语义;真正的过滤是 codePattern,它由 packageId 拼出)
     * @param codePattern 形如 {@code PKG10!_G%} 的 LIKE 模式
     */
    @org.apache.ibatis.annotations.Select("""
            SELECT g.id          AS group_id,
                   g.code        AS group_code,
                   g.name        AS group_name,
                   g.sort        AS group_sort,
                   g.deleted     AS group_deleted,
                   i.id          AS item_id,
                   i.code        AS item_code,
                   i.name        AS item_name,
                   i.unit        AS unit,
                   i.ref_range   AS ref_range,
                   i.result_type AS result_type,
                   i.sort        AS item_sort,
                   i.deleted     AS item_deleted
              FROM pms_group g
              LEFT JOIN pms_item i ON i.group_id = g.id
             WHERE g.code COLLATE utf8mb4_general_ci LIKE #{codePattern} COLLATE utf8mb4_general_ci ESCAPE '!'
             ORDER BY g.code, g.id, i.sort, i.id
            """)
    java.util.List<com.kangjian.cloud.product.pkg.vo.OwnedStructureRow> selectOwnedStructure(
            @org.apache.ibatis.annotations.Param("packageId") Long packageId,
            @org.apache.ibatis.annotations.Param("codePattern") String codePattern);

    /**
     * 原地更新专属组:名字 / 排序,顺便 {@code deleted = 0}。
     *
     * <p>{@code deleted = 0} 是给"删掉之后又在同一位置加回来"用的:code 唯一键还占在旧行上,
     * 复活它比插新行更省事,还能让 id 保持稳定。正常更新时它本来就是 0,是幂等的。
     * 不改 code(能匹配上就说明 code 已经对了)。
     */
    @org.apache.ibatis.annotations.Update("""
            UPDATE pms_group
               SET name = #{name}, sort = #{sort}, deleted = 0
             WHERE id = #{id}
            """)
    int updateGroup(@org.apache.ibatis.annotations.Param("id") Long id,
                    @org.apache.ibatis.annotations.Param("name") String name,
                    @org.apache.ibatis.annotations.Param("sort") int sort);

    /**
     * 原地更新检查项:名字 / code / 单位 / 参考范围 / 结果类型 / 排序,同样顺手 {@code deleted = 0}。
     *
     * <p>带 {@code code} 是为了兼容历史脏数据:code 为 NULL / 空串的项按 name 对齐成功后,
     * 要把规范 code 补写回去(见 {@code AdminPackageHandler#saveGroups} 的匹配逻辑)。
     */
    @org.apache.ibatis.annotations.Update("""
            UPDATE pms_item
               SET name        = #{name},
                   code        = #{code},
                   unit        = #{unit},
                   ref_range   = #{refRange},
                   result_type = #{resultType},
                   sort        = #{sort},
                   deleted     = 0
             WHERE id = #{id}
            """)
    int updateItem(@org.apache.ibatis.annotations.Param("id") Long id,
                   @org.apache.ibatis.annotations.Param("name") String name,
                   @org.apache.ibatis.annotations.Param("code") String code,
                   @org.apache.ibatis.annotations.Param("unit") String unit,
                   @org.apache.ibatis.annotations.Param("refRange") String refRange,
                   @org.apache.ibatis.annotations.Param("resultType") int resultType,
                   @org.apache.ibatis.annotations.Param("sort") int sort);

    /** 逻辑删检查项(不物理删:保留 id 与行,历史报告/订单快照不受影响) */
    @org.apache.ibatis.annotations.Update("""
            <script>
            UPDATE pms_item SET deleted = 1 WHERE id IN
             <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    int softDeleteItemsByIds(@org.apache.ibatis.annotations.Param("ids") java.util.Collection<Long> ids);

    /** 逻辑删检查组(只传本套餐专属组 id,共享组不会进来) */
    @org.apache.ibatis.annotations.Update("""
            <script>
            UPDATE pms_group SET deleted = 1 WHERE id IN
             <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    int softDeleteGroupsByIds(@org.apache.ibatis.annotations.Param("ids") java.util.Collection<Long> ids);

    /**
     * 只删指定组与本套餐的关联(共享组 / 本次保留的组一行不动)。
     *
     * <p>不能用 {@link #deletePackageGroupLinks(Long)}:它按 package_id 全删,
     * 会把共享组的关联一起删掉,而保存时又只 insert 了 dto 里的组 —— 共享组就从本套餐消失了。
     */
    @org.apache.ibatis.annotations.Delete("""
            <script>
            DELETE FROM pms_package_group
             WHERE package_id = #{packageId} AND group_id IN
             <foreach collection="groupIds" item="groupId" open="(" separator="," close=")">#{groupId}</foreach>
            </script>
            """)
    int deleteLinksByGroupIds(@org.apache.ibatis.annotations.Param("packageId") Long packageId,
                              @org.apache.ibatis.annotations.Param("groupIds") java.util.Collection<Long> groupIds);

    /**
     * 只更新关联的排序,<b>不动 sub_price</b>。
     *
     * <p>{@code sub_price} 是运营给这个套餐这一组配的价,保存结构不该把它冲回 0.00;
     * 以前的"删关联再 insert"每次都会写 0.00。
     */
    @org.apache.ibatis.annotations.Update("""
            UPDATE pms_package_group
               SET sort = #{sort}
             WHERE package_id = #{packageId} AND group_id = #{groupId}
            """)
    int updateLinkSort(@org.apache.ibatis.annotations.Param("packageId") Long packageId,
                       @org.apache.ibatis.annotations.Param("groupId") Long groupId,
                       @org.apache.ibatis.annotations.Param("sort") int sort);
}
