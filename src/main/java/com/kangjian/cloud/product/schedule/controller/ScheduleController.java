package com.kangjian.cloud.product.schedule.controller;

import com.kangjian.cloud.common.result.R;
import com.kangjian.cloud.product.schedule.service.ScheduleService;
import com.kangjian.cloud.product.schedule.vo.ScheduleDateVo;
import com.kangjian.cloud.product.schedule.vo.ScheduleVo;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import java.time.LocalDate;
import java.util.List;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

@RestController
@RequestMapping("/api/c")
@RequiredArgsConstructor
@Tag(name = "号源时段", description = "号源时段相关接口")
public class ScheduleController {

    private final ScheduleService scheduleService;
    @Operation(summary = "号源时段(按日期查询)")
    @GetMapping("/schedules")
    // Controller:参数设为可选
    public R<List<ScheduleVo>> list(
            @RequestParam(required = false) Long packageId,
            @RequestParam(required = false) Long storeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return R.ok(scheduleService.listByDate(packageId, storeId, date));
    }
    @GetMapping("/schedules/dates")
    @Operation(summary = "号源摘要(结算页 14 天号源条)")
    public R<List<ScheduleDateVo>> listDailyRemaining(
            @RequestParam(required = false) Long packageId,
            @RequestParam(required = false) Long storeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return R.ok(scheduleService.listDailyRemaining(packageId, storeId, from, to));
    }
}