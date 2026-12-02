package com.kangjian.cloud.admin.registry;

import com.kangjian.cloud.admin.support.AdminCrudHandler;
import com.kangjian.cloud.common.exception.BizException;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * domain 注册表:MIS 端所有管理页面共用一套接口,靠它把 {@code /api/admin/{domain}}
 * 路由到对应的 {@link AdminCrudHandler}。
 *
 * <p>★ 这是【显式注册】而不是反射自动映射:每个 domain 一个 Handler Bean,
 * Spring 注入进来后按 {@link AdminCrudHandler#domain()} 建索引。
 * 新增一个管理页 = 新写一个 Handler,@Component 一加就自动进表,不用改这里。
 *
 * <p>★ 未知 domain 抛业务异常 400「未知的管理模块: xxx」——
 * 而不是 NPE / 404 / 500,前端能直接看到是哪一页没注册。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AdminCrudRegistry {

    private final List<AdminCrudHandler<?>> handlers;
    private final Map<String, AdminCrudHandler<?>> byDomain = new LinkedHashMap<>();

    @PostConstruct
    public void init() {
        for (AdminCrudHandler<?> handler : handlers) {
            String domain = handler.domain();
            if (byDomain.containsKey(domain)) {
                throw new IllegalStateException("管理端 domain 重复注册: " + domain);
            }
            byDomain.put(domain, handler);
        }
        if (byDomain.isEmpty()) {
            // 一个都没注册进来 —— 说明 Handler 没被扫到/注入失败,启动就报出来,
            // 而不是等前端请求时一律收到"未知的管理模块"
            throw new IllegalStateException("没有注册任何管理域(MIS 通用 CRUD 无法工作)");
        }
        log.info("[MIS] 通用 CRUD 已注册 {} 个域: {}", byDomain.size(), String.join(", ", byDomain.keySet()));
    }

    /** 取一个域的处理器;没注册过 → 400 */
    public AdminCrudHandler<?> get(String domain) {
        AdminCrudHandler<?> handler = byDomain.get(domain);
        if (handler == null) {
            throw new BizException("未知的管理模块: " + domain);
        }
        return handler;
    }

    /** 已注册的 domain 列表(排查用,如启动日志 / 自检接口) */
    public Collection<String> domains() {
        return Collections.unmodifiableSet(byDomain.keySet());
    }
}
