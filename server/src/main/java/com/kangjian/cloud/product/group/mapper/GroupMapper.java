package com.kangjian.cloud.product.group.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.product.group.entity.GroupEntity;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 检查组字典 Mapper。
 *
 * <p>除了 MyBatis-Plus 的通用 CRUD,只补一条「按 code 查含已删除行」的查询:
 * {@code pms_group.code} 上有唯一键 {@code uk_group_code},逻辑删的行仍然占着 code,
 * 所以「删除后用同一个 code 重建」必须先认出那行并复活它,否则 INSERT 会撞唯一键。
 */
public interface GroupMapper extends BaseMapper<GroupEntity> {

    /**
     * 按 code 查组,<b>包含已逻辑删除的行</b>(用于重建时复活旧行)。
     *
     * <p>为什么不能直接用 {@code selectOne}:MyBatis-Plus 的 {@code @TableLogic}
     * 会自动给每条 SELECT 补 {@code deleted = 0},查不到已删的那行,INSERT 就会撞唯一键。
     * 这里显式绕过逻辑删除。
     */
    @Select("SELECT id, name, code, sort, status, create_time, update_time, deleted "
            + "FROM pms_group WHERE code = #{code} LIMIT 1")
    GroupEntity selectByCodeIncludingDeleted(@Param("code") String code);

    /** code 是否已被占用(含已删除行),新增前的唯一性预检,给用户一句能看懂的提示 */
    @Select("SELECT COUNT(*) FROM pms_group WHERE code = #{code}")
    long countByCode(@Param("code") String code);
}
