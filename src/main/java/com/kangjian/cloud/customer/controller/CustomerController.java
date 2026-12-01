package com.kangjian.cloud.customer.controller;

import com.kangjian.cloud.common.result.R;
import com.kangjian.cloud.customer.dto.FamilyMemberCreateDTO;
import com.kangjian.cloud.customer.dto.ProfileUpdateDTO;
import com.kangjian.cloud.customer.service.ProfileService;
import com.kangjian.cloud.customer.vo.FamilyMemberVO;
import com.kangjian.cloud.customer.vo.ProfileVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** C 端个人中心 + 家庭成员(需要登录) */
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

    @Operation(summary = "家庭成员列表")
    @GetMapping("/family")
    public R<List<FamilyMemberVO>> listFamily() {
        return R.ok(profileService.listFamily());
    }

    @Operation(summary = "新增家庭成员")
    @PostMapping("/family")
    public R<FamilyMemberVO> addFamily(@Valid @RequestBody FamilyMemberCreateDTO dto) {
        return R.ok(profileService.addFamily(dto));
    }

    @Operation(summary = "删除家庭成员")
    @DeleteMapping("/family/{id}")
    public R<Void> removeFamily(@PathVariable Long id) {
        profileService.removeFamily(id);
        return R.ok();
    }
}