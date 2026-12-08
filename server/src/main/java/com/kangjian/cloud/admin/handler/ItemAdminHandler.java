package com.kangjian.cloud.admin.handler;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.dto.AdminCrudQuery;
import com.kangjian.cloud.admin.support.AdminCrudHandler;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.product.group.mapper.GroupMapper;
import com.kangjian.cloud.product.item.entity.ItemEntity;
import com.kangjian.cloud.product.item.mapper.ItemMapper;
import com.kangjian.cloud.product.pkg.cache.PackageCacheService;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * domain = item → pms_item(检查项字典)。
 *
 * <p><b>这是检查项的唯一写入口。</b>与 {@link GroupAdminHandler} 一起构成检查结构字典:
 * 套餐只能引用组,差异用项级例外;组与项的内容只在这里维护。
 *
 * <p>前端列:id / groupId / groupName / name / code / unit / refRange / resultType / price / sort / status
 *
 * <p><b>删除校验</b>:被套餐登记为项级例外(state=0 排除 / state=1 加项)的项不能删,
 * 否则例外变成悬空行 —— 虽然组装侧会忽略脏数据,但用户会看到「例外列表里有一项查不到」。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ItemAdminHandler extends AdminCrudHandler<ItemEntity> {

    /** pms_item.status:1 启用 / 0 停用 */
    private static final Map<String, Integer> STATUS = dict("启用", 1, "停用", 0);
    private static final Map<Integer, String> STATUS_TEXT = invert(STATUS);

    /** 结果类型:1 数值 2 阴阳性 3 文本 4 图片。前端传中文或数字都认 */
    private static final Map<String, Integer> RESULT_TYPE =
            dict("数值", 1, "阴阳性", 2, "文本", 3, "图片", 4);

    /** code 前缀保留给历史专属组 */
    private static final String OWNED_PREFIX = "PKG";

    private final ItemMapper itemMapper;
    private final GroupMapper groupMapper;
    private final PackageMapper packageMapper;
    private final PackageCacheService packageCacheService;

    @Override
    public String domain() {
        return "item";
    }

    @Override
    protected String label() {
        return "检查项";
    }

    @Override
    protected BaseMapper<ItemEntity> mapper() {
        return itemMapper;
    }

    @Override
    protected ItemEntity newEntity() {
        return new ItemEntity();
    }

    @Override
    protected Long idOf(ItemEntity entity) {
        return entity.getId();
    }

    @Override
    protected List<String> keywordColumns() {
        return List.of("name", "code");
    }

    @Override
    protected Integer statusCode(String chinese) {
        return statusOf(STATUS, chinese);
    }

    @Override
    protected void applyDefaults(ItemEntity entity) {
        entity.setSort(0);
        entity.setStatus(1);
        entity.setResultType(1);                    // 默认数值型
        entity.setPrice(BigDecimal.ZERO);           // price NOT NULL
    }

    /** 按组内顺序排:同一组内 sort 升序,组之间按 group_id */
    @Override
    protected void applyOrder(QueryWrapper<ItemEntity> wrapper) {
        wrapper.orderByAsc("group_id", "sort", "id");
    }

    /**
     * 字典页按组过滤:前端左侧选一个组,右侧列该组的项。
     *
     * <p>{@code groupId} 走 {@link AdminCrudQuery} 的扩展字段;这里直接读 query,
     * 不改基类签名。
     */
    @Override
    protected void applyExtraFilter(QueryWrapper<ItemEntity> wrapper, AdminCrudQuery query) {
        if (query == null) {
            return;
        }
        Long groupId = query.getGroupId();
        if (groupId != null) {
            wrapper.eq("group_id", groupId);
        }
    }

    @Override
    protected Map<String, Object> toVO(ItemEntity e) {
        Map<String, Object> r = row();
        r.put("id", e.getId());
        r.put("groupId", e.getGroupId());
        r.put("groupName", null);       // fillComputed 覆盖
        r.put("name", e.getName());
        r.put("code", e.getCode());
        r.put("unit", e.getUnit());
        r.put("refRange", e.getRefRange());
        r.put("resultType", e.getResultType());
        r.put("price", e.getPrice());
        r.put("sort", e.getSort());
        r.put("status", labelOf(STATUS_TEXT, e.getStatus()));
        r.put("updatedAt", fmt(e.getUpdateTime()));
        return r;
    }

    @Override
    protected void fromDTO(Map<String, Object> dto, ItemEntity entity) {
        String name = text(dto, "name");
        if (name != null) {
            if (!StringUtils.hasText(name)) {
                throw new BizException("检查项名称不能为空");
            }
            if (name.length() > 100) {
                throw new BizException("检查项名称不能超过 100 个字");
            }
            entity.setName(name);
        }
        String code = text(dto, "code");
        if (code != null) {
            entity.setCode(normalizeCode(code));
        }
        String unit = text(dto, "unit");
        if (unit != null) {
            if (unit.length() > 20) {
                throw new BizException("单位不能超过 20 个字");
            }
            entity.setUnit(unit.isEmpty() ? null : unit);
        }
        String refRange = text(dto, "refRange");
        if (refRange != null) {
            if (refRange.length() > 100) {
                throw new BizException("参考范围不能超过 100 个字");
            }
            entity.setRefRange(refRange.isEmpty() ? null : refRange);
        }
        Integer resultType = codeOf(RESULT_TYPE, text(dto, "resultType"), "结果类型");
        if (resultType != null) {
            entity.setResultType(resultType);
        }
        BigDecimal price = decimalOf(dto, "price");
        if (price != null) {
            if (price.compareTo(BigDecimal.ZERO) < 0) {
                throw new BizException("单价不能为负数");
            }
            entity.setPrice(price);
        }
        Integer sort = intOf(dto, "sort");
        if (sort != null) {
            entity.setSort(sort);
        }
        Integer status = statusCode(text(dto, "status"));
        if (status != null) {
            entity.setStatus(status);
        }
        // groupId 只在新增时允许指定(改组等于把项搬到别的组,是另一个操作,
        // 容易和「组内排序」搞混,这里刻意不支持修改)
    }

    /** 新增:必须指定所属组,code 唯一,撞到已删行则复活 */
    @Override
    protected void beforeInsert(ItemEntity entity, Map<String, Object> dto) {
        if (!StringUtils.hasText(entity.getName())) {
            throw new BizException("检查项名称不能为空");
        }
        String code = entity.getCode();
        if (!StringUtils.hasText(code)) {
            throw new BizException("检查项编码不能为空");
        }
        if (code.toUpperCase(Locale.ROOT).startsWith(OWNED_PREFIX)) {
            throw new BizException("检查项编码不能以 PKG 开头(该前缀保留给历史专属项)");
        }
        // groupId 不走 fromDTO(那里刻意不收),这里从 dto 直接取
        Long groupId = parseGroupId(dto);
        if (groupId == null) {
            throw new BizException("必须指定所属检查组");
        }
        if (groupMapper.selectById(groupId) == null) {
            throw new BizException("所属检查组不存在或已删除: " + groupId);
        }
        entity.setGroupId(groupId);

        ItemEntity existing = itemMapper.selectByCodeIncludingDeleted(code);
        if (existing != null) {
            if (existing.getDeleted() == null || existing.getDeleted() == 0) {
                throw new BizException("检查项编码已存在: " + code);
            }
            log.info("[检查项] 编码 {} 命中已删除的项 id={},复活它", code, existing.getId());
            entity.setId(existing.getId());
        }
    }

    @Override
    protected void beforeUpdate(ItemEntity entity, Map<String, Object> dto) {
        if (!StringUtils.hasText(entity.getName())) {
            throw new BizException("检查项名称不能为空");
        }
        String code = entity.getCode();
        if (!StringUtils.hasText(code)) {
            throw new BizException("检查项编码不能为空");
        }
        if (code.toUpperCase(Locale.ROOT).startsWith(OWNED_PREFIX)) {
            throw new BizException("检查项编码不能以 PKG 开头(该前缀保留给历史专属项)");
        }
        ItemEntity other = itemMapper.selectByCodeIncludingDeleted(code);
        if (other != null && !Objects.equals(other.getId(), entity.getId())) {
            throw new BizException("检查项编码已被占用: " + code);
        }
    }

    /** 改项的参数(单位/参考范围/结果类型)会影响所有引用它的套餐详情 → 批量失效 */
    @Override
    protected void afterUpdate(ItemEntity entity, Map<String, Object> dto) {
        packageCacheService.evictAllAfterCommit();
    }

    @Override
    protected void afterInsert(ItemEntity entity, Map<String, Object> dto) {
        packageCacheService.evictAllAfterCommit();
    }

    /**
     * 删除:被套餐登记为例外的项不能删。
     *
     * <p>删了会让 {@code pms_package_item_state} 留下悬空行 —— 组装侧会忽略脏数据
     * (C 端不会 500),但编辑页的例外列表会显示「检查项不存在」,运营无从下手。
     * 明确拒绝并告诉用户有多少个套餐在用。
     */
    @Override
    protected void beforeDelete(ItemEntity entity) {
        long stateCount = packageMapper.countStatesUsingItem(entity.getId());
        if (stateCount > 0) {
            throw new BizException("该检查项被 " + stateCount + " 个套餐登记为例外(排除 / 加项),"
                    + "请先在套餐里取消该例外");
        }
    }

    @Override
    protected void afterDelete(ItemEntity entity) {
        packageCacheService.evictAllAfterCommit();
    }

    /** 补 groupName:一次批量查组名,不在循环里查库 */
    @Override
    protected void fillComputed(List<ItemEntity> entities, List<Map<String, Object>> rows) {
        if (entities.isEmpty()) {
            return;
        }
        List<Long> groupIds = entities.stream().map(ItemEntity::getGroupId)
                .filter(Objects::nonNull).distinct().toList();
        Map<Long, String> groupNames = new java.util.HashMap<>();
        if (!groupIds.isEmpty()) {
            for (com.kangjian.cloud.product.group.entity.GroupEntity g : groupMapper.selectBatchIds(groupIds)) {
                if (g != null && g.getId() != null) {
                    groupNames.put(g.getId(), g.getName());
                }
            }
        }
        for (int i = 0; i < entities.size(); i++) {
            Long groupId = entities.get(i).getGroupId();
            rows.get(i).put("groupName", groupId == null ? null : groupNames.get(groupId));
        }
    }

    /** groupId 可能是数字或字符串,前端 el-select 回传两种都可能 */
    private static Long parseGroupId(Map<String, Object> dto) {
        Object raw = dto == null ? null : dto.get("groupId");
        if (raw == null) {
            return null;
        }
        if (raw instanceof Number n) {
            return n.longValue();
        }
        String s = String.valueOf(raw).trim();
        if (s.isEmpty()) {
            return null;
        }
        try {
            return Long.valueOf(s);
        } catch (NumberFormatException e) {
            throw new BizException("「groupId」需要是数字,收到: " + s);
        }
    }

    /** code 统一大写去空格:code 是唯一键,大小写不一致会造成「看起来不同其实撞键」 */
    private static String normalizeCode(String code) {
        return code == null ? null : code.trim().toUpperCase(Locale.ROOT);
    }
}
