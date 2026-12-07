package com.kangjian.cloud.security;

import com.kangjian.cloud.admin.mapper.MenuMapper;
import com.kangjian.cloud.admin.mapper.RoleMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * MIS 端的权限点查询(用户 → 角色 → 菜单 → perms)。
 *
 * <p><b>为什么带 60 秒本地缓存:</b>管理端每个请求都要判一次权限,而这条查询是四表 JOIN。
 * 每次请求都查库等于给最简单的后台页面加一次额外 IO。缓存 60 秒后,
 * 改角色权限最多 1 分钟生效 —— 对后台来说这个延迟可以接受,改完立刻要生效时由
 * {@code UserAdminHandler} 主动 {@link #evict} 掉该用户的缓存。
 *
 * <p><b>为什么不是 Redis:</b>这是每台实例各自判权,不要求跨实例强一致;
 * 放 Redis 会多一次网络往返 + 一个故障点,保存的只是一条很便宜的查询。
 * 本地缓存的最大代价是"多实例之间生效时间不一致(≤60 秒)",对后台权限完全可接受。
 *
 * <p><b>super_admin 走通配:</b>role_code = super_admin 的角色直接给 {@code "*"},
 * 不依赖 sys_role_menu 里配了多少行。内置管理员由 AdminAccountInitializer 创建,
 * 如果种子数据漏配,没有这条通配就会出现"管理员进不去自己的后台"——
 * 那是比"权限过宽"更难查的故障。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PermissionService {

    /** 通配权限:拥有它 = 拥有一切 */
    public static final String ALL = "*";

    /** 内置超管角色编码,与 AdminAccountInitializer.DEFAULT_ROLE_CODE 保持一致 */
    private static final String SUPER_ROLE = "super_admin";

    /** 缓存有效期:60 秒 */
    private static final long TTL_MS = 60_000L;

    private final MenuMapper menuMapper;
    private final RoleMapper roleMapper;

    /** userId → 权限快照。只在用户第一次请求时写入,条目数与员工数同阶 */
    private final ConcurrentHashMap<Long, Snapshot> cache = new ConcurrentHashMap<>();

    private record Snapshot(List<String> roles, Set<String> perms, long loadedAt) {
        boolean expired() {
            return System.currentTimeMillis() - loadedAt > TTL_MS;
        }
    }

    /** 用户的权限点。无角色 → 空集合(不做隐式放行) */
    public Set<String> permsOf(Long userId) {
        return snapshotOf(userId).perms();
    }

    /** 用户的角色编码 */
    public List<String> rolesOf(Long userId) {
        return snapshotOf(userId).roles();
    }

    /** 是否拥有某个权限点。通配符 "*" 直接放行 */
    public boolean has(Long userId, String perm) {
        if (userId == null || perm == null) {
            return false;
        }
        Set<String> perms = permsOf(userId);
        return perms.contains(ALL) || perms.contains(perm);
    }

    /** 权限变更后主动失效(改角色、改角色菜单后调用),不必等 60 秒 */
    public void evict(Long userId) {
        if (userId != null) {
            cache.remove(userId);
            log.info("[权限] 缓存已失效 userId={}", userId);
        }
    }

    private Snapshot snapshotOf(Long userId) {
        if (userId == null) {
            return new Snapshot(List.of(), Set.of(), System.currentTimeMillis());
        }
        Snapshot cached = cache.get(userId);
        if (cached != null && !cached.expired()) {
            return cached;
        }
        Snapshot loaded = load(userId);
        cache.put(userId, loaded);
        return loaded;
    }

    /**
     * 真正查库。
     *
     * <p>查库异常时返回空权限而不是抛出去:权限表是后台配置,读不到它不应该让
     * 整个管理端 500。代价是这一刻管理端会按"无权限"处理(403),
     * 比"按有权限放行"安全 —— 权限系统出错时的默认值必须是拒绝。
     */
    private Snapshot load(Long userId) {
        try {
            List<String> roles = roleMapper.selectRoleCodesByUserId(userId);
            List<String> roleList = roles == null ? List.of() : List.copyOf(roles);
            if (roleList.contains(SUPER_ROLE)) {
                return new Snapshot(roleList, Set.of(ALL), System.currentTimeMillis());
            }
            List<String> perms = menuMapper.selectPermsByUserId(userId);
            return new Snapshot(roleList, perms == null ? Set.of() : Set.copyOf(perms), System.currentTimeMillis());
        } catch (RuntimeException e) {
            log.error("[权限] 读取用户权限失败,本次按无权限处理 userId={}", userId, e);
            return new Snapshot(List.of(), Set.of(), System.currentTimeMillis());
        }
    }
}
