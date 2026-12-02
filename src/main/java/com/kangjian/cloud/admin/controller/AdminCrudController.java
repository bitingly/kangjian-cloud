package com.kangjian.cloud.admin.controller;

import com.kangjian.cloud.admin.dto.AdminCrudQuery;
import com.kangjian.cloud.admin.registry.AdminCrudRegistry;
import com.kangjian.cloud.common.result.R;
import com.kangjian.cloud.common.result.RPage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * MIS 管理端通用 CRUD —— 一套接口覆盖所有管理页面,按 {domain} 路由到对应的 Handler。
 *
 * <p>前端 src/api/crud.js 的约定(这里必须严格对齐):
 * <pre>
 *   GET    /api/admin/{domain}?page&amp;size&amp;keyword&amp;status   列表 → { total, list }
 *   GET    /api/admin/{domain}/{id}                          详情
 *   POST   /api/admin/{domain}                               新增
 *   PUT    /api/admin/{domain}/{id}                          修改
 *   DELETE /api/admin/{domain}/{id}                          删除(逻辑删除)
 * </pre>
 *
 * <p>鉴权在 AuthInterceptor 里统一做:/api/admin/** 必须是 role=admin 的 token
 * (只有 /api/admin/auth/login 放行),C 端 customer 的 token 到这里会 403。
 *
 * <p>未知 domain 由注册表抛 400「未知的管理模块: xxx」。
 * 列表返回 RPage&lt;Map&gt;,Map 的 key 就是前端列的 prop(见各 Handler 的 toVO)。
 */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
@Tag(name = "MIS-通用CRUD", description = "13 个管理域共用的一套增删改查接口")
public class AdminCrudController {

    private final AdminCrudRegistry registry;

    @Operation(summary = "列表(分页)")
    @GetMapping("/{domain}")
    public R<RPage<Map<String, Object>>> list(@PathVariable String domain, AdminCrudQuery query) {
        return R.ok(registry.get(domain)
                .page(query.getPage(), query.getSize(), query.getKeyword(), query.getStatus()));
    }

    @Operation(summary = "详情")
    @GetMapping("/{domain}/{id}")
    public R<Map<String, Object>> detail(@PathVariable String domain, @PathVariable Long id) {
        return R.ok(registry.get(domain).detail(id));
    }

    @Operation(summary = "新增")
    @PostMapping("/{domain}")
    public R<Map<String, Object>> create(@PathVariable String domain,
                                         @RequestBody(required = false) Map<String, Object> body) {
        return R.ok(registry.get(domain).create(body));
    }

    @Operation(summary = "修改")
    @PutMapping("/{domain}/{id}")
    public R<Map<String, Object>> update(@PathVariable String domain, @PathVariable Long id,
                                         @RequestBody(required = false) Map<String, Object> body) {
        return R.ok(registry.get(domain).update(id, body));
    }

    @Operation(summary = "删除(逻辑删除)")
    @DeleteMapping("/{domain}/{id}")
    public R<Void> remove(@PathVariable String domain, @PathVariable Long id) {
        registry.get(domain).delete(id);
        return R.ok();
    }
}
