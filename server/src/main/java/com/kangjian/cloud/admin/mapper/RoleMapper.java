package com.kangjian.cloud.admin.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.entity.RoleEntity;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

public interface RoleMapper extends BaseMapper<RoleEntity> {

    /** 用户启用的角色编码(super_admin / operator ...)。权限点是从角色推出来的,这里给前端展示用 */
    @Select("""
            SELECT DISTINCT r.role_code
            FROM sys_role r
            JOIN sys_user_role ur ON ur.role_id = r.id
            WHERE ur.user_id = #{userId}
              AND r.status = 1 AND r.deleted = 0
            """)
    List<String> selectRoleCodesByUserId(@Param("userId") Long userId);

    /**
     * 一批用户的角色名(员工列表用)。
     *
     * <p>一次查完再在内存里分组,而不是每行查一次 —— 员工列表一页 10 行,
     * 逐行查就是 10 次往返,这正是项目里反复在修的 N+1。
     *
     * <p>返回 Map 而不是强类型:只需要 user_id → roleNames 的二元组,
     * 为它新建一个 DTO 类反而更重。
     */
    @Select("""
            <script>
            SELECT ur.user_id AS userId,
                   GROUP_CONCAT(r.role_name ORDER BY r.sort, r.id SEPARATOR ',') AS roleNames
            FROM sys_user_role ur
            JOIN sys_role r ON r.id = ur.role_id
            WHERE r.deleted = 0 AND ur.user_id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            GROUP BY ur.user_id
            </script>
            """)
    List<Map<String, Object>> selectRoleNamesByUserIds(@Param("ids") List<Long> ids);
}
