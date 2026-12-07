package com.kangjian.cloud.admin.log;

import com.kangjian.cloud.common.result.R;
import com.kangjian.cloud.common.result.RPage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * MIS 操作日志查询。
 *
 * <p><b>路径为什么是 {@code /oper-log} 而不是复用通用 CRUD：</b>
 * 通用 CRUD 的 {@code /api/admin/{domain}} 走的是"可增删改的业务域",
 * 而日志是只读的流水,混进去就要在 Handler 里把 create/update/delete 全部拒绝,
 * 还会让 {@code ?domain=oper-log} 出现在前端下拉里。这里单开一个只读接口更清楚。
 *
 * <p>Spring 的路径匹配里精确路径 {@code /api/admin/oper-log} 优先于
 * 模板路径 {@code /api/admin/{domain}},所以不会被通用 CRUD 抢走。
 *
 * <p>权限:在 {@code PermissionInterceptor} 里已登记为 {@code admin:oper-log:read},
 * 只有 super_admin(通配 {@code *})能看,operator 不在授权列表里 —— 审计日志
 * 看得到别人的操作,不属于"日常运营"该有的权限。
 */
@RestController
@RequestMapping("/api/admin/oper-log")
@RequiredArgsConstructor
@Tag(name = "MIS-操作日志", description = "管理端写操作的审计流水")
public class OperLogController {

    private final OperLogService operLogService;

    @Operation(summary = "操作日志列表(分页)")
    @GetMapping
    public R<RPage<OperLogVO>> list(@RequestParam(required = false) Integer page,
                                    @RequestParam(required = false) Integer size,
                                    @RequestParam(required = false) String keyword,
                                    @RequestParam(required = false) Integer status) {
        return R.ok(operLogService.page(page, size, keyword, status));
    }
}
