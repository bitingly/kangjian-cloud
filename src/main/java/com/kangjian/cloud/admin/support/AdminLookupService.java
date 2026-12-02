package com.kangjian.cloud.admin.support;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.kangjian.cloud.admin.entity.DeptEntity;
import com.kangjian.cloud.admin.entity.DictDataEntity;
import com.kangjian.cloud.admin.entity.MenuEntity;
import com.kangjian.cloud.admin.entity.RoleEntity;
import com.kangjian.cloud.admin.entity.RoleMenuEntity;
import com.kangjian.cloud.admin.entity.UserRoleEntity;
import com.kangjian.cloud.admin.mapper.DeptMapper;
import com.kangjian.cloud.admin.mapper.DictDataMapper;
import com.kangjian.cloud.admin.mapper.MenuMapper;
import com.kangjian.cloud.admin.mapper.RoleMapper;
import com.kangjian.cloud.admin.mapper.RoleMenuMapper;
import com.kangjian.cloud.admin.mapper.UserRoleMapper;
import com.kangjian.cloud.appointment.entity.AppointmentEntity;
import com.kangjian.cloud.appointment.mapper.AppointmentMapper;
import com.kangjian.cloud.order.entity.OrderEntity;
import com.kangjian.cloud.order.mapper.OrderMapper;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.system.entity.SysUser;
import com.kangjian.cloud.system.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 管理端列表的"批量补数据"服务。
 *
 * <p>★ 唯一的原则:绝不在循环里查库。
 * 列表接口的固定套路是 —— 先按条件分页查主表拿到本页 id,再用 {@code IN (...) + GROUP BY}
 * 或 {@code IN (...)} 一次查完统计/关联,最后在内存里按 id 拼到行数据上。
 * 一页 10 条,无论多少个计算字段,额外 SQL 都是常数条(通常是 1~4 条)。
 *
 * <p>聚合列都用【无下划线的别名】(cid / cnt / amt / lastdate):
 * MyBatis 在 mapUnderscoreToCamelCase=true 下对 Map 结果不做键名转换,
 * 用无下划线别名可以彻底避开"到底有没有被转驼峰"的疑问。
 */
@Component
@RequiredArgsConstructor
public class AdminLookupService {

    private final DeptMapper deptMapper;
    private final MenuMapper menuMapper;
    private final RoleMapper roleMapper;
    private final UserRoleMapper userRoleMapper;
    private final RoleMenuMapper roleMenuMapper;
    private final DictDataMapper dictDataMapper;
    private final SysUserMapper sysUserMapper;
    private final PackageMapper packageMapper;
    private final OrderMapper orderMapper;
    private final AppointmentMapper appointmentMapper;

    /* ==================== 名称类(上级部门 / 上级菜单 / 部门名) ==================== */

    /** id → 部门名。门店的「所属部门」、员工的「部门」都用它 */
    public Map<Long, String> deptNames(Collection<Long> deptIds) {
        if (isEmpty(deptIds)) {
            return Map.of();
        }
        List<DeptEntity> depts = deptMapper.selectList(
                new QueryWrapper<DeptEntity>().in("id", deptIds));
        Map<Long, String> map = new HashMap<>();
        for (DeptEntity dept : depts) {
            map.put(dept.getId(), dept.getName());
        }
        return map;
    }

    /** id → 菜单名。菜单页的「上级菜单」用它 */
    public Map<Long, String> menuNames(Collection<Long> menuIds) {
        if (isEmpty(menuIds)) {
            return Map.of();
        }
        List<MenuEntity> menus = menuMapper.selectList(
                new QueryWrapper<MenuEntity>().in("id", menuIds));
        Map<Long, String> map = new HashMap<>();
        for (MenuEntity menu : menus) {
            map.put(menu.getId(), menu.getName());
        }
        return map;
    }

    /* ==================== 计数字段 ==================== */

    /** 分类 id → 套餐数(pms_package 一次 GROUP BY) */
    public Map<Long, Long> packageCountByCategory(Collection<Long> categoryIds) {
        if (isEmpty(categoryIds)) {
            return Map.of();
        }
        QueryWrapper<PackageEntity> wrapper = new QueryWrapper<>();
        wrapper.select("category_id AS cid", "COUNT(*) AS cnt")
                .in("category_id", categoryIds)
                .groupBy("category_id");
        Map<Long, Long> map = new HashMap<>();
        for (Map<String, Object> row : packageMapper.selectMaps(wrapper)) {
            Long cid = asLongOrNull(row.get("cid"));
            if (cid != null) {
                map.put(cid, asLong(row.get("cnt")));
            }
        }
        return map;
    }

    /** 部门 id → 员工数(sys_user 一次 GROUP BY;@TableLogic 会自动带 deleted = 0) */
    public Map<Long, Long> userCountByDept(Collection<Long> deptIds) {
        if (isEmpty(deptIds)) {
            return Map.of();
        }
        QueryWrapper<SysUser> wrapper = new QueryWrapper<>();
        wrapper.select("dept_id AS did", "COUNT(*) AS cnt")
                .in("dept_id", deptIds)
                .groupBy("dept_id");
        Map<Long, Long> map = new HashMap<>();
        for (Map<String, Object> row : sysUserMapper.selectMaps(wrapper)) {
            Long did = asLongOrNull(row.get("did"));
            if (did != null) {
                map.put(did, asLong(row.get("cnt")));
            }
        }
        return map;
    }

    /** 角色 id → 已分配菜单数(sys_role_menu 一次 GROUP BY) */
    public Map<Long, Long> menuCountByRole(Collection<Long> roleIds) {
        if (isEmpty(roleIds)) {
            return Map.of();
        }
        QueryWrapper<RoleMenuEntity> wrapper = new QueryWrapper<>();
        wrapper.select("role_id AS rid", "COUNT(*) AS cnt")
                .in("role_id", roleIds)
                .groupBy("role_id");
        Map<Long, Long> map = new HashMap<>();
        for (Map<String, Object> row : roleMenuMapper.selectMaps(wrapper)) {
            Long rid = asLongOrNull(row.get("rid"));
            if (rid != null) {
                map.put(rid, asLong(row.get("cnt")));
            }
        }
        return map;
    }

    /** 角色 id → 用户数(sys_user_role 一次 GROUP BY) */
    public Map<Long, Long> userCountByRole(Collection<Long> roleIds) {
        if (isEmpty(roleIds)) {
            return Map.of();
        }
        QueryWrapper<UserRoleEntity> wrapper = new QueryWrapper<>();
        wrapper.select("role_id AS rid", "COUNT(*) AS cnt")
                .in("role_id", roleIds)
                .groupBy("role_id");
        Map<Long, Long> map = new HashMap<>();
        for (Map<String, Object> row : userRoleMapper.selectMaps(wrapper)) {
            Long rid = asLongOrNull(row.get("rid"));
            if (rid != null) {
                map.put(rid, asLong(row.get("cnt")));
            }
        }
        return map;
    }

    /** 字典类型编码 → 字典项数量(sys_dict_data 一次 GROUP BY) */
    public Map<String, Long> dictDataCount(Collection<String> dictTypes) {
        if (isEmpty(dictTypes)) {
            return Map.of();
        }
        QueryWrapper<DictDataEntity> wrapper = new QueryWrapper<>();
        wrapper.select("dict_type AS dt", "COUNT(*) AS cnt")
                .in("dict_type", dictTypes)
                .groupBy("dict_type");
        Map<String, Long> map = new HashMap<>();
        for (Map<String, Object> row : dictDataMapper.selectMaps(wrapper)) {
            Object dt = row.get("dt");
            if (dt != null) {
                map.put(String.valueOf(dt), asLong(row.get("cnt")));
            }
        }
        return map;
    }

    /* ==================== 客户 360:订单聚合 / 最近体检 ==================== */

    /**
     * 客户 id → (订单数, 累计消费)。
     * ★ 口径:只统计"已付款且没取消"的订单 status ∈ (1 已支付待约号, 2 已预约待体检, 3 已完成)。
     *   0 待支付不算消费,4 已取消 / 5 退款中也不算 —— 否则客户档案的"累计消费"会虚高。
     *   金额取 pay_amount(实付,已扣优惠)。
     */
    public Map<Long, OrderStat> orderStats(Collection<Long> customerIds) {
        if (isEmpty(customerIds)) {
            return Map.of();
        }
        QueryWrapper<OrderEntity> wrapper = new QueryWrapper<>();
        wrapper.select("customer_id AS cid", "COUNT(*) AS cnt", "COALESCE(SUM(pay_amount), 0) AS amt")
                .in("customer_id", customerIds)
                .in("status", List.of(1, 2, 3))
                .groupBy("customer_id");
        Map<Long, OrderStat> map = new LinkedHashMap<>();
        for (Map<String, Object> row : orderMapper.selectMaps(wrapper)) {
            Long cid = asLongOrNull(row.get("cid"));
            if (cid != null) {
                map.put(cid, new OrderStat(asLong(row.get("cnt")), asDecimal(row.get("amt"))));
            }
        }
        return map;
    }

    /**
     * 客户 id → 上次体检日期(app_appointment 一次 GROUP BY MAX(exam_date))。
     * ★ 只算有效预约 status ∈ (0 待体检, 1 已完成);已取消(2)/已改约(3)不算"去过体检"。
     */
    public Map<Long, LocalDate> lastExamDates(Collection<Long> customerIds) {
        if (isEmpty(customerIds)) {
            return Map.of();
        }
        QueryWrapper<AppointmentEntity> wrapper = new QueryWrapper<>();
        wrapper.select("customer_id AS cid", "MAX(exam_date) AS lastdate")
                .in("customer_id", customerIds)
                .in("status", List.of(0, 1))
                .groupBy("customer_id");
        Map<Long, LocalDate> map = new HashMap<>();
        for (Map<String, Object> row : appointmentMapper.selectMaps(wrapper)) {
            Long cid = asLongOrNull(row.get("cid"));
            LocalDate date = asDate(row.get("lastdate"));
            if (cid != null && date != null) {
                map.put(cid, date);
            }
        }
        return map;
    }

    /* ==================== 员工角色 ==================== */

    /** 用户 id → 角色名列表(sys_user_role → sys_role,两次 IN 查询,不 JOIN 也不 N+1) */
    public Map<Long, List<String>> roleNamesByUser(Collection<Long> userIds) {
        if (isEmpty(userIds)) {
            return Map.of();
        }
        List<UserRoleEntity> links = userRoleMapper.selectList(
                new QueryWrapper<UserRoleEntity>().in("user_id", userIds));
        if (links.isEmpty()) {
            return Map.of();
        }
        Set<Long> roleIds = links.stream()
                .map(UserRoleEntity::getRoleId)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(HashSet::new));
        Map<Long, String> roleNames = new HashMap<>();
        if (!roleIds.isEmpty()) {
            List<RoleEntity> roles = roleMapper.selectList(
                    new QueryWrapper<RoleEntity>().in("id", roleIds));
            for (RoleEntity role : roles) {
                roleNames.put(role.getId(), role.getRoleName());
            }
        }
        Map<Long, List<String>> map = new HashMap<>();
        for (UserRoleEntity link : links) {
            String name = roleNames.get(link.getRoleId());
            if (name == null) {
                continue;
            }
            map.computeIfAbsent(link.getUserId(), key -> new ArrayList<>()).add(name);
        }
        return map;
    }

    /* ==================== 类型转换 ==================== */

    /** 订单聚合结果 */
    public record OrderStat(long count, BigDecimal amount) {
    }

    private static boolean isEmpty(Collection<?> collection) {
        return collection == null || collection.isEmpty();
    }

    private static Long asLongOrNull(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null) {
            return null;
        }
        try {
            return Long.valueOf(value.toString().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static long asLong(Object value) {
        Long number = asLongOrNull(value);
        return number == null ? 0L : number;
    }

    private static BigDecimal asDecimal(Object value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return new BigDecimal(number.toString());
        }
        try {
            return new BigDecimal(value.toString().trim());
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    private static LocalDate asDate(Object value) {
        if (value instanceof LocalDate date) {
            return date;
        }
        if (value instanceof LocalDateTime dateTime) {
            return dateTime.toLocalDate();
        }
        if (value instanceof java.sql.Date date) {
            return date.toLocalDate();
        }
        if (value instanceof java.util.Date date) {
            return date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
        }
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value.toString().trim());
        } catch (Exception e) {
            return null;
        }
    }
}
