package com.kangjian.cloud.admin.controller;

import com.kangjian.cloud.admin.service.AdminStatsService;
import com.kangjian.cloud.common.result.R;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * MIS 统计接口:工作台与数据看板。
 */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
@Tag(name = "MIS-统计", description = "工作台 / 数据看板")
public class AdminStatsController {

    private final AdminStatsService statsService;

    @Operation(summary = "工作台概览")
    @GetMapping("/dashboard")
    public R<Map<String, Object>> dashboard() {
        return R.ok(statsService.dashboard());
    }

    @Operation(summary = "看板总览")
    @GetMapping("/stats/overview")
    public R<Map<String, Object>> overview() {
        return R.ok(statsService.overview());
    }

    @Operation(summary = "看板明细(套餐/门店/月趋势)")
    @GetMapping("/stats/detail")
    public R<Map<String, Object>> detail() {
        return R.ok(statsService.detail());
    }
}
