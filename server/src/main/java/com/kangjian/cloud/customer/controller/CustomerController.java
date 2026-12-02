package com.kangjian.cloud.customer.controller;

import com.kangjian.cloud.common.result.R;
import com.kangjian.cloud.customer.dto.ProfileUpdateDTO;
import com.kangjian.cloud.customer.service.ProfileService;
import com.kangjian.cloud.customer.vo.ProfileVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** C 端个人中心(需要登录) */
@RestController
@RequestMapping("/api/c")
@RequiredArgsConstructor
@Tag(name = "C端-个人中心")
public class CustomerController {

    private final ProfileService profileService;

    @Operation(summary = "我的资料")
    @GetMapping("/profile")
    public R<ProfileVO> getProfile() {
        return R.ok(profileService.getProfile());
    }

    @Operation(summary = "修改资料(姓名/性别/生日)")
    @PutMapping("/profile")
    public R<ProfileVO> updateProfile(@Valid @RequestBody ProfileUpdateDTO dto) {
        return R.ok(profileService.updateProfile(dto));
    }
}