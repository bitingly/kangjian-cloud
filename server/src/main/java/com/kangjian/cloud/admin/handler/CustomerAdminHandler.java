package com.kangjian.cloud.admin.handler;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.support.AdminCrudHandler;
import com.kangjian.cloud.admin.support.AdminLookupService;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.customer.entity.CustomerEntity;
import com.kangjian.cloud.customer.mapper.CustomerMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * domain = customer → cus_customer(客户档案 / 客户 360)。
 * 前端列:id / name / phone / idCard / gender / age / memberLevel / orderCount / totalAmount / lastExamDate
 *
 * <p>字段来源(和表里不一样的地方):
 * <ul>
 *   <li>name = real_name(为空时退回 nickname)</li>
 *   <li>idCard = id_card_mask(只展示脱敏值,C 端的 hash / 密文列不碰)</li>
 *   <li>gender = gender(0未知 1男 2女;前端 genderText 就是按数字判断的)</li>
 *   <li>age = birthday 折算(表单里的 age 回写为 birthday,见 fromDTO)</li>
 *   <li>memberLevel = level(1普通 2银卡 3金卡)</li>
 *   <li>orderCount / totalAmount = oms_order 聚合(已付款且未取消的单)</li>
 *   <li>lastExamDate = app_appointment 的 MAX(exam_date)(未取消的有效预约)</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class CustomerAdminHandler extends AdminCrudHandler<CustomerEntity> {

    /** cus_customer.level:1 普通 / 2 银卡 / 3 金卡 */
    private static final Map<String, Integer> LEVEL = dict("普通会员", 1, "银卡会员", 2, "金卡会员", 3);
    private static final Map<Integer, String> LEVEL_TEXT = invert(LEVEL);
    /** cus_customer.status:1 正常 / 0 停用(前端下拉就叫"正常 / 停用") */
    private static final Map<String, Integer> STATUS = dict("正常", 1, "停用", 0);
    private static final Map<Integer, String> STATUS_TEXT = invert(STATUS);

    private final CustomerMapper customerMapper;
    private final AdminLookupService lookup;

    @Override
    public String domain() {
        return "customer";
    }

    @Override
    protected String label() {
        return "客户";
    }

    @Override
    protected BaseMapper<CustomerEntity> mapper() {
        return customerMapper;
    }

    @Override
    protected CustomerEntity newEntity() {
        return new CustomerEntity();
    }

    @Override
    protected Long idOf(CustomerEntity entity) {
        return entity.getId();
    }

    @Override
    protected List<String> keywordColumns() {
        // 前端 placeholder:姓名 / 手机号
        return List.of("real_name", "nickname", "phone");
    }

    @Override
    protected Integer statusCode(String chinese) {
        return statusOf(STATUS, chinese);
    }

    @Override
    protected void applyDefaults(CustomerEntity entity) {
        entity.setStatus(1);
        entity.setLevel(1);
        entity.setGender(0);
    }

    @Override
    protected Map<String, Object> toVO(CustomerEntity entity) {
        Map<String, Object> row = row();
        row.put("id", entity.getId());
        row.put("name", pickName(entity));
        row.put("phone", entity.getPhone());
        row.put("idCard", entity.getIdCardMask());
        row.put("gender", entity.getGender() == null ? 0 : entity.getGender());
        row.put("age", ageOf(entity.getBirthday()));
        row.put("memberLevel", labelOf(LEVEL_TEXT, entity.getLevel()));
        row.put("orderCount", 0);       // fillComputed 里补
        row.put("totalAmount", BigDecimal.ZERO);
        row.put("lastExamDate", null);
        return row;
    }

    @Override
    protected void fromDTO(Map<String, Object> dto, CustomerEntity entity) {
        String name = text(dto, "name");
        if (name != null) {
            entity.setRealName(name);
        }
        String phone = text(dto, "phone");
        if (phone != null) {
            // 空串统一存 NULL:uk_customer_phone 是唯一索引,多个空串会互相撞
            entity.setPhone(StringUtils.hasText(phone) ? phone : null);
        }
        String idCard = text(dto, "idCard");
        if (idCard != null) {
            entity.setIdCardMask(maskIdCard(idCard));
        }
        Integer gender = genderValue(text(dto, "gender"));
        if (gender != null) {
            entity.setGender(gender);
        }
        Integer age = intOf(dto, "age");
        if (age != null && age > 0 && age <= 150) {
            // 表单只有"年龄"没有生日:换算成生日存库(展示时再折算回来)
            entity.setBirthday(LocalDate.now().minusYears(age));
        }
        Integer status = statusCode(text(dto, "status"));
        if (status != null) {
            entity.setStatus(status);
        }
        // memberLevel(level)/orderCount/totalAmount/lastExamDate 都是算出来的 → 不写
    }

    @Override
    protected void fillComputed(List<CustomerEntity> entities, List<Map<String, Object>> rows) {
        if (entities.isEmpty()) {
            return;
        }
        List<Long> ids = entities.stream().map(CustomerEntity::getId).filter(Objects::nonNull).toList();
        if (ids.isEmpty()) {
            return;
        }
        // 两次批量聚合:订单数/累计消费、上次体检日期
        Map<Long, AdminLookupService.OrderStat> stats = lookup.orderStats(ids);
        Map<Long, LocalDate> lastExams = lookup.lastExamDates(ids);
        for (int i = 0; i < entities.size(); i++) {
            Long id = entities.get(i).getId();
            if (id == null) {
                continue;
            }
            AdminLookupService.OrderStat stat = stats.get(id);
            rows.get(i).put("orderCount", stat == null ? 0L : stat.count());
            rows.get(i).put("totalAmount", stat == null ? BigDecimal.ZERO : stat.amount());
            rows.get(i).put("lastExamDate", fmt(lastExams.get(id)));
        }
    }

    private static String pickName(CustomerEntity entity) {
        if (StringUtils.hasText(entity.getRealName())) {
            return entity.getRealName();
        }
        return entity.getNickname();
    }

    /** 表单里性别可能是中文(下拉框就是中文)也可能是数字,都收 */
    private static Integer genderValue(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String v = value.trim();
        return switch (v) {
            case "男", "1" -> 1;
            case "女", "2" -> 2;
            case "未知", "0" -> 0;
            default -> throw new BizException("「性别」不支持的值: " + v + "(可选: 男 / 女 / 未知)");
        };
    }

    /** 明文身份证 → 脱敏值;已经是脱敏串(带 *)的按原样存 */
    private static String maskIdCard(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String v = value.trim();
        if (v.length() < 15) {
            return v;
        }
        return v.substring(0, 6) + "**********" + v.substring(v.length() - 4);
    }
}
