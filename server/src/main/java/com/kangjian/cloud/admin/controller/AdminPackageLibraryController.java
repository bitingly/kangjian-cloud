package com.kangjian.cloud.admin.controller;

import com.kangjian.cloud.common.result.R;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.pkg.vo.PackageItemDetailVo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理端「检查项库」:编辑套餐结构时,从这里挑检查项加进某个组。
 *
 * <p>只返回公共检查组(code 不以 PKG 开头)下的项。别的套餐的专属组是它自己
 * 编辑过的副本,拿来复用等于把别人的改动抄进来。
 *
 * <p>路径是三段,刻意避开 {@code AdminCrudController} 的 {@code /{domain}/{id}}
 * (两段)——否则 {@code library} 会被当成 id 去做 Long 转换,直接 400。
 * 权限按 {@code admin:package:write} 判定,见 {@code PermissionInterceptor} 的推导规则:
 * 只有 {@code GET /api/admin/{domain}} 是 read,更深的路径都算 write。
 */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
@Tag(name = "MIS-套餐检查项库", description = "编辑套餐结构时选择检查项")
public class AdminPackageLibraryController {

    private final PackageMapper packageMapper;

    @Operation(summary = "可复用的检查项库(公共检查组下的项)")
    @GetMapping("/package/items/library")
    public R<List<PackageItemDetailVo>> library() {
        return R.ok(packageMapper.selectLibraryItems());
    }
}
