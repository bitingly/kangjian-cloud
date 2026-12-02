package com.kangjian.cloud.admin.support;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.kangjian.cloud.admin.dto.AdminCrudQuery;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.common.result.RPage;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一个管理域(domain)的通用 CRUD 处理器 —— 模板方法模式。
 * <p>
 * 公共动作(分页/详情/新增/修改/删除、关键字拼条件、类型转换、逻辑删除)只写一遍,
 * 子类只描述差异,原因:
 * 1. 前端 prop 与数据库列名经常不一致,必须显式映射,反射同名映射会漏字段;
 * 2. status 的中文字典每个域都不同,由子类各自给出;
 * 3. 计算字段(套餐数/订单数/角色名)需按 id 集合批量查,不能逐行查。
 * <p>
 * 行数据用 LinkedHashMap 输出,key 即前端 prop,避免实体加了字段而 VO 漏加。
 *
 * @param <E> 实体类型(MP 的 BaseMapper 泛型决定表名)
 */
public abstract class AdminCrudHandler<E> {

    /** 时间统一按这个格式出给前端:前端表格直接 {{ row.prop }} 显示,不做二次格式化 */
    private static final DateTimeFormatter FMT_DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter FMT_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter FMT_DATE_TIME_MINUTE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private static final int DEFAULT_SIZE = 10;
    private static final int MAX_SIZE = 200;

    /* ==================== 子类必须实现 ==================== */

    /** 前端传的 domain,如 category / store / user */
    public abstract String domain();

    /** 中文域名,只用于报错文案,如「分类」 */
    protected abstract String label();

    /** 本域的主表 Mapper(MP 靠它的泛型知道表名) */
    protected abstract BaseMapper<E> mapper();

    /** 新建一个空实体(不反射,显式 new) */
    protected abstract E newEntity();

    /** 主键(getter 显式给出,避免对泛型做反射) */
    protected abstract Long idOf(E entity);

    /** 实体 → 前端行数据(字段名 = 前端列的 prop) */
    protected abstract Map<String, Object> toVO(E entity);

    /**
     * 前端表单 → 实体。只写白名单字段;字段不存在时【不要】动实体
     * (修改时传进来的实体是"库里的当前值",不动就等于保留原值)。
     */
    protected abstract void fromDTO(Map<String, Object> dto, E entity);

    /** 关键字模糊匹配哪些列(数据库列名,不是前端 prop) */
    protected abstract List<String> keywordColumns();

    /** 中文状态 → 数据库 tinyint;domain 没有 status 列时实现成 return null */
    protected abstract Integer statusCode(String chinese);

    /* ==================== 子类可选覆盖 ==================== */

    /** 新增时的库默认值(NOT NULL 列、状态默认 1 等) */
    protected void applyDefaults(E entity) {
    }

    /** 插入前校验 / 补关联(如门店自动建部门) */
    protected void beforeInsert(E entity, Map<String, Object> dto) {
    }

    /** 插入后写关联表(如员工-角色) */
    protected void afterInsert(E entity, Map<String, Object> dto) {
    }

    /** 更新前校验 / 同步关联(如角色名回写) */
    protected void beforeUpdate(E entity, Map<String, Object> dto) {
    }

    /** 更新后写关联表(如套餐的检查组结构):此时主表已落库,可以安全按 id 重建子表 */
    protected void afterUpdate(E entity, Map<String, Object> dto) {
    }

    protected void beforeDelete(E entity) {
    }

    protected void afterDelete(E entity) {
    }

    /** 列表/详情批量补计算字段:entities[i] 与 rows[i] 一一对应 */
    protected void fillComputed(List<E> entities, List<Map<String, Object>> rows) {
    }

    /** 日志类页面:只读,拒绝新增 / 修改 / 删除 */
    protected boolean readonly() {
        return false;
    }

    /** 列表附加过滤条件(子类按业务覆盖,如只查当天、只查有效记录) */
    protected void applyFilter(QueryWrapper<E> wrapper) {
    }

    /** 前端额外查询参数(date / storeName)的过滤入口,基础四个参数之外的都在这里落 */
    protected void applyExtraFilter(QueryWrapper<E> wrapper, AdminCrudQuery query) {
    }

    /** 默认排序:新数据在前 */
    protected void applyOrder(QueryWrapper<E> wrapper) {
        wrapper.orderByDesc("id");
    }

    /** 状态过滤;活动这种"按时间推导状态"的域覆盖它 */
    protected void applyStatusFilter(QueryWrapper<E> wrapper, String chinese) {
        if (!StringUtils.hasText(chinese)) {
            return;
        }
        Integer code = statusCode(chinese.trim());
        if (code != null) {
            wrapper.eq("status", code);
        }
    }

    /* ==================== 对外的 5 个动作 ==================== */

    /** 列表:真分页(IPage 的 total),关键字模糊 + status 中文过滤 */
    public RPage<Map<String, Object>> page(Integer page, Integer size, String keyword, String status) {
        return page(page, size, keyword, status, null);
    }

    /** 带扩展条件的列表:预约 / 排期要按日期、门店过滤,这两个参数不在基础签名里 */
    public RPage<Map<String, Object>> page(AdminCrudQuery query) {
        AdminCrudQuery q = query == null ? new AdminCrudQuery() : query;
        return page(q.getPage(), q.getSize(), q.getKeyword(), q.getStatus(), q);
    }

    private RPage<Map<String, Object>> page(Integer page, Integer size, String keyword,
                                            String status, AdminCrudQuery query) {
        long current = (page == null || page < 1) ? 1L : page;
        long limit = (size == null || size < 1) ? DEFAULT_SIZE : Math.min(size, MAX_SIZE);

        QueryWrapper<E> wrapper = new QueryWrapper<>();
        applyKeyword(wrapper, keyword);
        applyStatusFilter(wrapper, status);
        applyFilter(wrapper);
        if (query != null) {
            applyExtraFilter(wrapper, query);
        }
        applyOrder(wrapper);

        Page<E> mpPage = new Page<>(current, limit);
        IPage<E> result = mapper().selectPage(mpPage, wrapper);

        List<E> entities = result.getRecords();
        List<Map<String, Object>> rows = new ArrayList<>(entities.size());
        for (E entity : entities) {
            rows.add(toVO(entity));
        }
        fillComputed(entities, rows);
        return RPage.of(result.getTotal(), rows);
    }

    /** 详情 */
    public Map<String, Object> detail(Long id) {
        return view(require(id));
    }

    /** 新增 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> create(Map<String, Object> dto) {
        assertWritable();
        Map<String, Object> body = dto == null ? Collections.emptyMap() : dto;
        E entity = newEntity();
        applyDefaults(entity);
        fromDTO(body, entity);
        beforeInsert(entity, body);
        mapper().insert(entity);
        afterInsert(entity, body);
        return view(entity);
    }

    /** 修改:id 只从路径取,body 里的 id 不采信 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> update(Long id, Map<String, Object> dto) {
        assertWritable();
        Map<String, Object> body = dto == null ? Collections.emptyMap() : dto;
        E entity = require(id);
        fromDTO(body, entity);
        beforeUpdate(entity, body);
        mapper().updateById(entity);
        afterUpdate(entity, body);
        // 重新读一次:update_time 是库/自动填充写的,不回读会拿到旧值(规则页的"更新时间"就靠它)
        return view(require(id));
    }

    /** 删除:逻辑删除(@TableLogic 置 deleted = 1),不物理删 */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        assertWritable();
        E entity = require(id);
        beforeDelete(entity);
        mapper().deleteById(id);
        afterDelete(entity);
    }

    /* ==================== 内部 ==================== */

    private void assertWritable() {
        if (readonly()) {
            throw new BizException(label() + "是只读数据,不支持新增 / 修改 / 删除");
        }
    }

    private E require(Long id) {
        if (id == null) {
            throw new BizException(label() + " ID 不能为空");
        }
        E entity = mapper().selectById(id);
        if (entity == null) {
            throw new BizException(404, label() + "不存在或已删除");
        }
        return entity;
    }

    private Map<String, Object> view(E entity) {
        Map<String, Object> row = toVO(entity);
        fillComputed(Collections.singletonList(entity), Collections.singletonList(row));
        return row;
    }

    private void applyKeyword(QueryWrapper<E> wrapper, String keyword) {
        String kw = keyword == null ? null : keyword.trim();
        List<String> columns = keywordColumns();
        if (!StringUtils.hasText(kw) || columns == null || columns.isEmpty()) {
            return;
        }
        wrapper.and(q -> {
            for (int i = 0; i < columns.size(); i++) {
                if (i > 0) {
                    q.or();
                }
                q.like(columns.get(i), kw);
            }
        });
    }

    /* ==================== 子类用的小工具 ==================== */

    /** 新建一个有序行(前端列的 prop → 值) */
    protected static Map<String, Object> row() {
        return new LinkedHashMap<>();
    }

    /** 中文 → code 字典,如 dict("启用", 1, "停用", 0) */
    protected static Map<String, Integer> dict(Object... pairs) {
        Map<String, Integer> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put(String.valueOf(pairs[i]), ((Number) pairs[i + 1]).intValue());
        }
        return Collections.unmodifiableMap(map);
    }

    /** code → 中文(字典反向) */
    protected static Map<Integer, String> invert(Map<String, Integer> dict) {
        Map<Integer, String> map = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : dict.entrySet()) {
            map.putIfAbsent(entry.getValue(), entry.getKey());
        }
        return Collections.unmodifiableMap(map);
    }

    /**
     * 只读枚举的 code → 中文,如 textDict(0, "其他", 1, "新增")。
     * 用于那些"只展示、不参与过滤和写入"的列(操作日志的 business_type)。
     */
    protected static Map<Integer, String> textDict(Object... pairs) {
        Map<Integer, String> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put(((Number) pairs[i]).intValue(), String.valueOf(pairs[i + 1]));
        }
        return Collections.unmodifiableMap(map);
    }

    /** 中文值 → code;空白返回 null,认不出的值直接 400 并列出可选值(比默默查不到数据好排查) */
    protected static Integer codeOf(Map<String, Integer> dict, String value, String fieldLabel) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String key = value.trim();
        Integer code = dict.get(key);
        if (code == null && key.matches("-?\\d+")) {
            code = Integer.valueOf(key);
        }
        if (code == null) {
            throw new BizException("「" + fieldLabel + "」不支持的值: " + key
                    + "(可选: " + String.join(" / ", dict.keySet()) + ")");
        }
        return code;
    }

    /** 中文状态 → code(过滤条件 / 表单都用它) */
    protected static Integer statusOf(Map<String, Integer> dict, String chinese) {
        return codeOf(dict, chinese, "状态");
    }

    /** code → 中文(列表展示) */
    protected static String labelOf(Map<Integer, String> dict, Integer code) {
        if (code == null) {
            return null;
        }
        String text = dict.get(code);
        return text == null ? String.valueOf(code) : text;
    }

    /** 取字符串:key 不存在返回 null(表示"没传,别动"),传了空串则返回 ""(表示"清空") */
    protected static String text(Map<String, Object> body, String key) {
        if (body == null || !body.containsKey(key)) {
            return null;
        }
        Object value = body.get(key);
        return value == null ? null : String.valueOf(value).trim();
    }

    protected static Integer intOf(Map<String, Object> body, String key) {
        String value = text(body, key);
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException ignored) {
            // 前端 el-input-number 偶尔会传出 10.0 这种形式,按 BigDecimal 截断取整
        }
        try {
            return new BigDecimal(value).intValue();
        } catch (NumberFormatException e) {
            throw new BizException("「" + key + "」需要是数字,收到: " + value);
        }
    }

    protected static BigDecimal decimalOf(Map<String, Object> body, String key) {
        String value = text(body, key);
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            return new BigDecimal(value);
        } catch (NumberFormatException e) {
            throw new BizException("「" + key + "」需要是金额,收到: " + value);
        }
    }

    /**
     * 解析时间。前端编辑弹窗把行数据原样回传,所以这里要能吃三种写法:
     * "2026-01-01 08:30:00" / "2026-01-01T08:30:00"(ISO)/ "2026-01-01"。
     */
    protected static LocalDateTime dateTimeOf(Map<String, Object> body, String key) {
        String value = text(body, key);
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String v = value.trim().replace('T', ' ');
        int dot = v.indexOf('.');
        if (dot > 0) {
            v = v.substring(0, dot);
        }
        if (v.endsWith("Z")) {
            v = v.substring(0, v.length() - 1).trim();
        }
        try {
            if (v.length() == 10) {
                return LocalDate.parse(v, FMT_DATE).atStartOfDay();
            }
            if (v.length() == 16) {
                return LocalDateTime.parse(v, FMT_DATE_TIME_MINUTE);
            }
            if (v.length() > 19) {
                v = v.substring(0, 19);
            }
            return LocalDateTime.parse(v, FMT_DATE_TIME);
        } catch (DateTimeParseException e) {
            throw new BizException("「" + key + "」时间格式不正确: " + value + "(示例: 2026-01-01 08:30:00)");
        }
    }

    /** 解析日期(只要 yyyy-MM-dd) */
    protected static LocalDate dateOf(Map<String, Object> body, String key) {
        LocalDateTime dateTime = dateTimeOf(body, key);
        return dateTime == null ? null : dateTime.toLocalDate();
    }

    protected static String fmt(LocalDateTime dateTime) {
        return dateTime == null ? null : dateTime.format(FMT_DATE_TIME);
    }

    protected static String fmt(LocalDate date) {
        return date == null ? null : date.format(FMT_DATE);
    }

    /** 生日 → 年龄;没生日就没有年龄(前端显示 —) */
    protected static Integer ageOf(LocalDate birthday) {
        if (birthday == null) {
            return null;
        }
        return Period.between(birthday, LocalDate.now()).getYears();
    }
}
