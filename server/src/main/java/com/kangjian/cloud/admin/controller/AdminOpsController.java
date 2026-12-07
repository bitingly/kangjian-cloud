package com.kangjian.cloud.admin.controller;

import com.kangjian.cloud.admin.log.BusinessType;
import com.kangjian.cloud.admin.log.OperLog;
import com.kangjian.cloud.admin.service.AdminOpsService;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.common.result.R;
import com.kangjian.cloud.security.UserContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * MIS 现场操作接口:叫号队列、签到核销。
 * 均在 /api/admin/** 下,由 AuthInterceptor 校验 role=admin。
 */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
@Tag(name = "MIS-现场操作", description = "叫号队列 / 签到核销")
public class AdminOpsController {

    private final AdminOpsService opsService;

    @Operation(summary = "当天叫号队列")
    @GetMapping("/queue")
    public R<List<Map<String, Object>>> queue() {
        return R.ok(opsService.queueList());
    }

    @Operation(summary = "叫号:置为检查中")
    @OperLog(title = "叫号队列", type = BusinessType.UPDATE)
    @PostMapping("/queue/call")
    public R<Void> call(@RequestBody Map<String, Object> body) {
        opsService.callQueue(requireId(body));
        return R.ok();
    }

    @Operation(summary = "完成体检:置为已完成并生成报告")
    @OperLog(title = "完成体检", type = BusinessType.UPDATE)
    @PostMapping("/queue/finish")
    public R<Map<String, Object>> finish(@RequestBody Map<String, Object> body) {
        return R.ok(opsService.finishQueue(requireId(body), UserContext.getUserId()));
    }

    @Operation(summary = "签到核销(排队号或预约单号)")
    @OperLog(title = "签到核销", type = BusinessType.UPDATE)
    @PostMapping("/checkin")
    public R<Map<String, Object>> checkin(@RequestBody Map<String, String> body) {
        return R.ok(opsService.checkinByCode(body.get("checkinCode"), UserContext.getUserId()));
    }

    private Long requireId(Map<String, Object> body) {
        Object v = body == null ? null : body.get("id");
        if (v == null) {
            throw new BizException("缺少参数 id");
        }
        try {
            return Long.valueOf(String.valueOf(v));
        } catch (NumberFormatException e) {
            throw new BizException("参数 id 不是合法数字");
        }
    }
}
