package com.kangjian.cloud.customer.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.customer.dto.FamilyMemberCreateDTO;
import com.kangjian.cloud.customer.dto.ProfileUpdateDTO;
import com.kangjian.cloud.customer.entity.CustomerEntity;
import com.kangjian.cloud.customer.entity.FamilyMemberEntity;
import com.kangjian.cloud.customer.mapper.CustomerMapper;
import com.kangjian.cloud.customer.mapper.FamilyMemberMapper;
import com.kangjian.cloud.customer.vo.FamilyMemberVO;
import com.kangjian.cloud.customer.vo.ProfileVO;
import com.kangjian.cloud.security.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.Period;
import java.time.format.DateTimeParseException;
import java.util.List;

/** 个人中心 + 家庭成员。所有查询都带 customerId,防越权。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProfileService {

    private final CustomerMapper customerMapper;
    private final FamilyMemberMapper familyMemberMapper;

    /** 会员等级码 → 名称 */
    private static String levelName(Integer level) {
        if (level == null) return "普通会员";
        return switch (level) {
            case 2 -> "银卡会员";
            case 3 -> "金卡会员";
            case 4 -> "钻石会员";
            default -> "普通会员";
        };
    }

    /** 手机号脱敏:138****8000 */
    static String maskPhone(String phone) {
        if (!StringUtils.hasText(phone) || phone.length() < 7) return phone;
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }

    /** 邮箱脱敏:ab***@qq.com */
    static String maskEmail(String email) {
        if (!StringUtils.hasText(email)) return email;
        int at = email.indexOf('@');
        if (at <= 1) return email;
        String head = email.substring(0, Math.min(2, at));
        return head + "***" + email.substring(at);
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

    public List<FamilyMemberVO> listFamily() {
        Long customerId = UserContext.getUserId();
        return familyMemberMapper.selectList(new LambdaQueryWrapper<FamilyMemberEntity>()
                        .eq(FamilyMemberEntity::getCustomerId, customerId)
                        .orderByDesc(FamilyMemberEntity::getId))
                .stream().map(ProfileService::toFamilyVO).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public FamilyMemberVO addFamily(FamilyMemberCreateDTO dto) {
        Long customerId = UserContext.getUserId();

        FamilyMemberEntity e = new FamilyMemberEntity();
        e.setCustomerId(customerId);
        e.setName(dto.getName().trim());
        e.setRelation(dto.getRelation().trim());
        e.setGender(dto.getGender() == null ? 0 : dto.getGender());
        e.setPhone(dto.getPhone());
        // ★ 前端只收年龄:换算成生日(当年 - 年龄 的 1 月 1 日),精度只到年
        if (dto.getAge() != null) {
            e.setBirthday(LocalDate.now().minusYears(dto.getAge()).withDayOfMonth(1).withMonth(1));
        }
        familyMemberMapper.insert(e);
        log.info("[用户] 新增家庭成员 customer={} name={}", customerId, e.getName());
        return toFamilyVO(e);
    }

    @Transactional(rollbackFor = Exception.class)
    public void removeFamily(Long id) {
        Long customerId = UserContext.getUserId();
        // ★ 只能删自己的:带上 customerId 条件
        int rows = familyMemberMapper.delete(new LambdaQueryWrapper<FamilyMemberEntity>()
                .eq(FamilyMemberEntity::getId, id)
                .eq(FamilyMemberEntity::getCustomerId, customerId));
        if (rows == 0) {
            throw new BizException("家庭成员不存在");
        }
        log.info("[用户] 删除家庭成员 customer={} id={}", customerId, id);
    }

    private static String displayName(CustomerEntity c) {
        if (StringUtils.hasText(c.getRealName())) return c.getRealName();
        if (StringUtils.hasText(c.getNickname())) return c.getNickname();
        return c.getUsername();
    }

    private static FamilyMemberVO toFamilyVO(FamilyMemberEntity e) {
        Integer age = e.getBirthday() == null ? null
                : Period.between(e.getBirthday(), LocalDate.now()).getYears();
        return FamilyMemberVO.builder()
                .id(e.getId())
                .name(e.getName())
                .relation(e.getRelation())
                .age(age)
                .gender(e.getGender())
                .phone(maskPhone(e.getPhone()))
                .idCard(e.getIdCardMask())
                .build();
    }
}