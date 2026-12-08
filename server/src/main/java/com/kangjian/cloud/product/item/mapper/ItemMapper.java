package com.kangjian.cloud.product.item.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.product.item.entity.ItemEntity;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 检查项字典 Mapper。
 *
 * <p>补两条查询:按 code 查含已删除行(重建时复活,理由同 {@code GroupMapper}),
 * 以及按组统计未删除的项数(删除检查组前的校验)。
 */
public interface ItemMapper extends BaseMapper<ItemEntity> {

    /**
     * 按 code 查项,<b>包含已逻辑删除的行</b>(重建时复活旧行,避开 uk_item_code)。
     */
    @Select("SELECT id, group_id, name, code, unit, ref_range, result_type, price, sort, status, "
            + "create_time, update_time, deleted "
            + "FROM pms_item WHERE code = #{code} LIMIT 1")
    ItemEntity selectByCodeIncludingDeleted(@Param("code") String code);

    /** code 是否已被占用(含已删除行) */
    @Select("SELECT COUNT(*) FROM pms_item WHERE code = #{code}")
    long countByCode(@Param("code") String code);

    /**
     * 逻辑删除某组下全部未删除的检查项 —— 删除检查组时级联用。
     *
     * <p>用显式 SQL 而不是 {@code BaseMapper.delete(Wrapper)}:后者依赖 {@code @TableLogic}
     * 的自动改写,一旦全局逻辑删除配置变动,这里会悄悄变成物理删,而级联删项是不可逆的。
     *
     * <p>不动物理行:历史报告 / 体检记录按 item_id 关联的是快照,保留行才能让它们继续可查。
     */
    @org.apache.ibatis.annotations.Update(
            "UPDATE pms_item SET deleted = 1 WHERE group_id = #{groupId} AND deleted = 0")
    int softDeleteByGroupId(@Param("groupId") Long groupId);

    /**
     * 某组下未删除项的 id 列表(级联删组时,先取 id 才能清掉指向它们的项级例外)。
     *
     * <p>必须在删项<b>之前</b>调用:删完就查不到了,而清例外需要 item_id。
     */
    @Select("SELECT id FROM pms_item WHERE group_id = #{groupId} AND deleted = 0")
    java.util.List<Long> selectIdsByGroupId(@Param("groupId") Long groupId);

    /**
     * 批量统计每个组下的项数(列表页用,避免 N+1)。
     *
     * <p>返回 [{groupId, cnt}];没有项的组不会出现在结果里,调用方按 0 兜底。
     */
    @Select("""
            <script>
            SELECT group_id AS groupId, COUNT(*) AS cnt
              FROM pms_item
             WHERE deleted = 0 AND group_id IN
             <foreach collection="groupIds" item="id" open="(" separator="," close=")">#{id}</foreach>
             GROUP BY group_id
            </script>
            """)
    java.util.List<java.util.Map<String, Object>> countByGroupIds(
            @Param("groupIds") java.util.Collection<Long> groupIds);

    /** 该项所属的组是否仍是专属组(字典页不应编辑专属组的项,那些行由 V29 归并) */    @Select("SELECT g.code FROM pms_item i JOIN pms_group g ON g.id = i.group_id "
            + "WHERE i.id = #{itemId} LIMIT 1")
    String selectGroupCodeOfItem(@Param("itemId") Long itemId);
}
