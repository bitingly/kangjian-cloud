package com.kangjian.cloud.customer.service;

import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.common.util.MaskUtil;
import com.kangjian.cloud.customer.dto.ProfileUpdateDTO;
import com.kangjian.cloud.customer.entity.CustomerEntity;
import com.kangjian.cloud.customer.mapper.CustomerMapper;
import com.kangjian.cloud.customer.vo.ProfileVO;
import com.kangjian.cloud.security.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/** 个人中心。只读自己的资料 + 允许改姓名/性别/生日。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProfileService {

    private final CustomerMapper customerMapper;

    /** 会员等级码 → 名称 */
    private static String levelName(Integer level) {
        if (level == null) {
            return "普通会员";
        }
        return switch (level) {
            case 2 -> "银卡会员";
            case 3 -> "金卡会员";
            case 4 -> "钻石会员";
            default -> "普通会员";
        };
    }

    /* 性别:★ 以库为准(V1__init.sql `gender` TINYINT '0未知 1男 2女') */
    private static final int GENDER_UNKNOWN = 0;
    private static final int GENDER_MALE    = 1;
    private static final int GENDER_FEMALE  = 2;

    /** 合法值 {0,1,2};越界一律拒绝,不再原样落库(P1-13) */
    static void checkGender(Integer gender) {
        if (gender == null) {
            return;
        }
        if (gender != GENDER_UNKNOWN && gender != GENDER_MALE && gender != GENDER_FEMALE) {
            throw new BizException("性别取值不合法");
        }
    }

    public ProfileVO getProfile() {
        Long customerId = UserContext.getUserId();
        CustomerEntity c = customerMapper.selectById(customerId);
        if (c == null) {
            throw new BizException("用户不存在");
        }
        return ProfileVO.builder()
                .name(displayName(c))
                .phone(MaskUtil.maskPhone(c.getPhone()))
                .idCard(c.getIdCardMask())
                .gender(c.getGender())
                .birthday(c.getBirthday() == null ? null : c.getBirthday().toString())
                .memberLevelName(levelName(c.getLevel()))
                .level(c.getLevel())
                .email(MaskUtil.maskEmail(c.getEmail()))
                .build();
    }

    @Transactional(rollbackFor = Exception.class)
    public ProfileVO updateProfile(ProfileUpdateDTO dto) {
        Long customerId = UserContext.getUserId();

        CustomerEntity update = new CustomerEntity();
        update.setId(customerId);
        if (StringUtils.hasText(dto.getName())) {
            update.setRealName(dto.getName().trim());
        }
        if (dto.getGender() != null) {
            checkGender(dto.getGender());
            update.setGender(dto.getGender());
        }
        if (StringUtils.hasText(dto.getBirthday())) {
            try {
                update.setBirthday(LocalDate.parse(dto.getBirthday().trim()));
            } catch (DateTimeParseException e) {
                throw new BizException("生日格式不正确");
            }
        }
        customerMapper.updateById(update);
        log.info("[用户] 资料已更新 customer={}", customerId);
        return getProfile();
    }

    private static String displayName(CustomerEntity c) {
        if (StringUtils.hasText(c.getRealName())) {
            return c.getRealName();
        }
        if (StringUtils.hasText(c.getNickname())) {
            return c.getNickname();
        }
        return c.getUsername();
    }
}