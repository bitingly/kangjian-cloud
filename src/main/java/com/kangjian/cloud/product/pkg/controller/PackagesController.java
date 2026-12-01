package com.kangjian.cloud.product.pkg.controller;

import com.kangjian.cloud.common.result.R;
import com.kangjian.cloud.common.result.RPage;
import com.kangjian.cloud.product.pkg.service.PackageService;
import com.kangjian.cloud.product.pkg.vo.PackageVo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 套餐接口(免登录)。分类接口在 CategoryController */
@RestController
@RequiredArgsConstructor
@Tag(name = "体检套餐", description = "体检套餐相关接口")
public class PackagesController {

    private final PackageService packageService;

    /**
     * GET /api/c/packages?page=1&size=12&keyword=&sortBy=
     */
    @Operation(summary = "套餐列表(分页 + 关键字 + 排序)")
    @GetMapping("/api/c/packages")
    public R<RPage<PackageVo>> packages(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "12") int size,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String sortBy) {
        return R.ok(packageService.page(page, size, categoryId, keyword, sortBy));
    }

    @Operation(summary = "套餐详情")
    @GetMapping("/api/c/packages/{id}")
    public R<PackageVo> packageDetail(@PathVariable int id) {
        return R.ok(packageService.detail((long) id));
    }
}