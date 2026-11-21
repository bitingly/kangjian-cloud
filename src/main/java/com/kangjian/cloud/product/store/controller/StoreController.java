package com.kangjian.cloud.product.store.controller;

import com.kangjian.cloud.common.result.R;
import com.kangjian.cloud.product.store.entity.StoreEntity;
import com.kangjian.cloud.product.store.service.StoreService;
import com.kangjian.cloud.product.store.vo.StoreVo;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
@Tag(name = "店铺接口")
public class StoreController {
    private final StoreService storeService;
    @Schema(description = "店铺列表")
    @GetMapping("/api/c/stores")
    public R<List<StoreVo>> list() {
        return R.ok(storeService.list());
    }
}
