package com.kangjian.cloud.customer.service;

import com.kangjian.cloud.common.exception.BizException;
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

    /** 手机号脱敏:138****8000 */
    static String maskPhone(String phone) {
        if (!StringUtils.hasText(phone) || phone.length() < 7) {
            return phone;
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }

    /** 邮箱脱敏:ab***@qq.com */
    static String maskEmail(String email) {
        if (!StringUtils.hasText(email)) {
            return email;
        }
        int at = email.indexOf('@');
        if (at <= 1) {
            return email;
        }
        return email.substring(0, Math.min(2, at)) + "***" + email.substring(at);
    }

    public ProfileVO getProfile() {
        Long customerId = UserContext.getUserId();
        CustomerEntity c = customerMapper.selectById(customerId);
        if (c == null) {
            throw new BizException("用户不存在");
        }
        return ProfileVO.builder()
                .name(displayName(c))
                .phone(maskPhone(c.getPhone()))
                .idCard(c.getIdCardMask())
                .gender(c.getGender())
                .birthday(c.getBirthday() == null ? null : c.getBirthday().toString())
                .memberLevelName(levelName(c.getLevel()))
                .level(c.getLevel())
                .email(maskEmail(c.getEmail()))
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