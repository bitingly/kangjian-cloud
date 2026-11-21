package com.kangjian.cloud.product.category.controller;

import com.kangjian.cloud.common.result.R;
import com.kangjian.cloud.product.category.service.CategoryService;
import com.kangjian.cloud.product.category.vo.CategoryVo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 套餐分类接口(免登录) */
@RestController
@RequiredArgsConstructor
@Tag(name = "体检套餐-分类", description = "套餐分类相关接口")
public class CategoryController {

    private final CategoryService categoryService;

    /**
     * GET /api/c/categories → 扁平分类列表
     */
    @Operation(summary = "套餐分类列表")
    @GetMapping("/api/c/categories")
    public R<List<CategoryVo>> categories() {
        return R.ok(categoryService.listCategory());
    }
}
