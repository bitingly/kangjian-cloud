package com.kangjian.cloud.admin.handler;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.support.AdminCrudHandler;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.product.category.entity.CategoryEntity;
import com.kangjian.cloud.product.category.mapper.CategoryMapper;
import com.kangjian.cloud.product.pkg.cache.PackageCacheService;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.pkg.vo.PackageCountVo;
import com.kangjian.cloud.product.pkg.vo.PackageItemDetailVo;
import com.kangjian.cloud.product.pkg.vo.GroupCodeVo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * domain = package → pms_package。
 *
 * <p>前端列名和实体字段不一致:category 是分类名(库里存 category_id)、
 * originPrice 对应 original_price、desc 对应 description。
 * groupCount / itemCount 来自 pms_package_group × pms_item 的统计,
 * 检查项明细只在详情(单条)时带上,列表不做 N+1。
 */
@Component
@RequiredArgsConstructor
public class AdminPackageHandler extends AdminCrudHandler<PackageEntity> {

    private static final Map<String, Integer> STATUS = dict("上线", 1, "下线", 0);
    private static final Map<Integer, String> STATUS_TEXT = invert(STATUS);

    /** 结构重建的上限:防前端误传一个巨大的数组把库写爆 */
    private static final int MAX_GROUPS = 50;
    private static final int MAX_ITEMS = 500;

    private final PackageMapper packageMapper;
    private final CategoryMapper categoryMapper;
    /**
     * 套餐详情有 Redis 缓存,所以这里所有写操作都必须失效缓存。
     * 这是 C 端详情缓存唯一的"一致性入口":MIS 改完东西,C 端下次读才会回源到新数据。
     */
    private final PackageCacheService packageCacheService;

    @Override
    public String domain() {
        return "package";
    }

    @Override
    protected String label() {
        return "套餐";
    }

    @Override
    protected BaseMapper<PackageEntity> mapper() {
        return packageMapper;
    }

    @Override
    protected PackageEntity newEntity() {
        return new PackageEntity();
    }

    @Override
    protected Long idOf(PackageEntity entity) {
        return entity.getId();
    }

    @Override
    protected Map<String, Object> toVO(PackageEntity e) {
        Map<String, Object> r = row();
        r.put("id", e.getId());
        r.put("name", e.getName());
        r.put("category", null);
        r.put("price", e.getPrice());
        r.put("originPrice", e.getOriginalPrice());
        r.put("desc", e.getDescription());
        r.put("sales", e.getSales());
        r.put("groupCount", 0);
        r.put("itemCount", 0);
        r.put("status", labelOf(STATUS_TEXT, e.getStatus()));
        r.put("updatedAt", fmt(e.getUpdateTime()));
        r.put("groups", Collections.emptyList());
        return r;
    }

    @Override
    protected void fillComputed(List<PackageEntity> entities, List<Map<String, Object>> rows) {
        if (entities.isEmpty()) {
            return;
        }
        Set<Long> categoryIds = new HashSet<>();
        for (PackageEntity e : entities) {
            if (e.getCategoryId() != null) {
                categoryIds.add(e.getCategoryId());
            }
        }
        Map<Long, String> categoryNames = categoryIds.isEmpty() ? Collections.emptyMap()
                : categoryMapper.selectBatchIds(categoryIds).stream()
                .collect(Collectors.toMap(CategoryEntity::getId, CategoryEntity::getName, (a, b) -> a));

        List<Long> ids = entities.stream().map(PackageEntity::getId).filter(Objects::nonNull).toList();
        Map<Long, PackageCountVo> counts = ids.isEmpty() ? Collections.emptyMap()
                : packageMapper.selectCountsByPackageIds(ids).stream()
                .collect(Collectors.toMap(PackageCountVo::getPackageId, c -> c, (a, b) -> a));

        // 详情(单条)才拼检查项结构,列表只给组数/项数
        boolean single = entities.size() == 1;
        for (int i = 0; i < entities.size(); i++) {
            PackageEntity e = entities.get(i);
            Map<String, Object> r = rows.get(i);
            r.put("category", categoryNames.get(e.getCategoryId()));
            PackageCountVo c = counts.get(e.getId());
            r.put("groupCount", c == null || c.getGroupCount() == null ? 0 : c.getGroupCount());
            r.put("itemCount", c == null || c.getItemCount() == null ? 0 : c.getItemCount());
            if (single) {
                r.put("groups", groupsOf(e.getId()));
            }
        }
    }

    @Override
    protected void applyDefaults(PackageEntity entity) {
        entity.setSales(0);
        entity.setStatus(1);
    }

    /**
     * 新增:主表拿到 id 之后再建检查组结构。
     *
     * <p>新增也要失效缓存:同一个 id 之前可能被人查过并且缓存了 __NULL__(空标记),
     * 不删的话新套餐在一小段 TTL 内仍然返回"套餐不存在或已下架"。
     */
    @Override
    protected void afterInsert(PackageEntity entity, Map<String, Object> dto) {
        saveGroups(entity.getId(), dto);
        packageCacheService.evictDetailAfterCommit(entity.getId());
    }

    /**
     * 修改:同样在落库后重建结构;dto 里没有 groups 就不动(比如只改上下架)。
     *
     * <p>改价格 / 改名字 / 改检查组 / 上下架都会走到这里,所以统一在这里失效详情缓存。
     */
    @Override
    protected void afterUpdate(PackageEntity entity, Map<String, Object> dto) {
        saveGroups(entity.getId(), dto);
        packageCacheService.evictDetailAfterCommit(entity.getId());
    }

    /** 删除(逻辑删除)后同样要失效,否则"已删除"的套餐还能从缓存里读到,直到 TTL 到期 */
    @Override
    protected void afterDelete(PackageEntity entity) {
        packageCacheService.evictDetailAfterCommit(entity.getId());
    }

    /**
     * 重建套餐的检查组 / 检查项。
     *
     * <p>组在库里是共享的,直接改会把别的套餐一起改掉,所以这里给每个套餐生成专属组,
     * code 前缀 {@code PKG{packageId}_G} 标记归属;保存时按前缀先删干净再插一遍。
     * 结构数据量很小(演示数据 3 组 8 项),整体重建比逐条 diff 简单且不会残留孤儿行。
     */
    private void saveGroups(Long packageId, Map<String, Object> dto) {
        if (dto == null || !dto.containsKey("groups")) {
            return;
        }
        Object raw = dto.get("groups");
        if (raw == null) {
            return;
        }
        if (!(raw instanceof List<?> groupList)) {
            throw new BizException("「检查组」格式不正确");
        }
        if (groupList.size() > MAX_GROUPS) {
            throw new BizException("检查组最多 " + MAX_GROUPS + " 组");
        }

        // 先删自己的:只删本套餐专属的组(code 前缀 PKG{id}_G),共享组只解除关联不删
        // 顺序不能反:项靠 group_id 定位,组删了项就找不回来了
        List<Long> linkedGroupIds = packageMapper.selectPackageGroupIds(packageId);
        List<Long> ownedGroupIds = new ArrayList<>();
        if (linkedGroupIds != null && !linkedGroupIds.isEmpty()) {
            String prefix = "PKG" + packageId + "_G";
            List<GroupCodeVo> codes = packageMapper.selectGroupCodes(linkedGroupIds);
            for (GroupCodeVo g : codes == null ? List.<GroupCodeVo>of() : codes) {
                if (g.getCode() != null && g.getCode().startsWith(prefix)) {
                    ownedGroupIds.add(g.getId());
                }
            }
        }
        if (!ownedGroupIds.isEmpty()) {
            packageMapper.deleteItemsByGroupIds(ownedGroupIds);
        }
        packageMapper.deletePackageGroupLinks(packageId);
        if (!ownedGroupIds.isEmpty()) {
            packageMapper.deleteGroupsByIds(ownedGroupIds);
        }

        int totalItems = 0;
        int groupIndex = 0;
        for (Object g : groupList) {
            if (!(g instanceof Map<?, ?> group)) {
                throw new BizException("「检查组」格式不正确");
            }
            String groupName = clean(group.get("name"), 50, "检查组名称");
            if (groupName.isEmpty()) {
                continue;   // 空名组直接跳过,不报错(前端删空后可能留个空壳)
            }
            List<?> items = group.get("items") instanceof List<?> list ? list : List.of();
            List<Map<?, ?>> validItems = new ArrayList<>();
            for (Object it : items) {
                if (!(it instanceof Map<?, ?> item)) {
                    continue;
                }
                String itemName = clean(item.get("name"), 100, "检查项名称");
                if (!itemName.isEmpty()) {
                    validItems.add(item);
                }
            }
            if (validItems.isEmpty()) {
                continue;   // 没有检查项的组没有意义,不落库
            }
            totalItems += validItems.size();
            if (totalItems > MAX_ITEMS) {
                throw new BizException("检查项最多 " + MAX_ITEMS + " 项");
            }

            groupIndex++;
            String groupCode = "PKG" + packageId + "_G" + groupIndex;
            packageMapper.insertGroup(groupName, groupCode, groupIndex);
            // 事务内是同一个连接,紧跟 insert 取 LAST_INSERT_ID() 拿到刚建的组 id
            Long groupId = packageMapper.lastInsertId();
            if (groupId == null) {
                throw new BizException("检查组保存失败,请重试");
            }
            packageMapper.insertPackageGroup(packageId, groupId, groupIndex);

            int itemIndex = 0;
            for (Map<?, ?> item : validItems) {
                itemIndex++;
                packageMapper.insertItem(
                        groupId,
                        clean(item.get("name"), 100, "检查项名称"),
                        groupCode + "_I" + itemIndex,
                        clean(item.get("unit"), 20, "单位"),
                        clean(item.get("refRange"), 100, "参考范围"),
                        parseResultType(item.get("resultType")),
                        itemIndex);
            }
        }
    }

    /** 取字符串并做长度校验;超长直接报错,不静默截断(截断后用户以为存进去了) */
    private static String clean(Object value, int maxLength, String fieldLabel) {
        if (value == null) {
            return "";
        }
        String s = String.valueOf(value).trim();
        if (s.length() > maxLength) {
            throw new BizException("「" + fieldLabel + "」不能超过 " + maxLength + " 个字");
        }
        return s;
    }

    /**
     * 结果类型 1数值 2阴阳性 3文本 4图片。
     * 缺省或非法一律按 1(数值):报告录入的异常判定按类型分流,
     * 拿到 0 或 99 这类值会让 {@code ReportItemAnalyzer} 落到未知分支。
     */
    private static int parseResultType(Object value) {
        if (value == null) {
            return 1;
        }
        try {
            int type = Integer.parseInt(String.valueOf(value).trim());
            return (type >= 1 && type <= 4) ? type : 1;
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    @Override
    protected void fromDTO(Map<String, Object> dto, PackageEntity entity) {
        String name = text(dto, "name");
        if (name != null) {
            entity.setName(name);
        }
        String category = text(dto, "category");
        if (category != null) {
            entity.setCategoryId(resolveCategoryId(category));
        }
        java.math.BigDecimal price = decimalOf(dto, "price");
        if (price != null) {
            entity.setPrice(price);
        }
        java.math.BigDecimal originPrice = decimalOf(dto, "originPrice");
        if (originPrice != null) {
            entity.setOriginalPrice(originPrice);
        }
        String desc = text(dto, "desc");
        if (desc != null) {
            entity.setDescription(desc);
        }
        String status = text(dto, "status");
        if (status != null && !status.isEmpty()) {
            entity.setStatus(codeOf(STATUS, status, "状态"));
        }
    }

    @Override
    protected List<String> keywordColumns() {
        return List.of("name");
    }

    @Override
    protected Integer statusCode(String chinese) {
        return statusOf(STATUS, chinese);
    }

    private Long resolveCategoryId(String name) {
        CategoryEntity category = categoryMapper.selectOne(new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<CategoryEntity>()
                .eq("name", name).last("LIMIT 1"));
        // 分类名允许不存在时忽略,不阻塞套餐保存
        return category == null ? null : category.getId();
    }

    /**
     * 管理端详情的检查项结构。
     *
     * <p>用 {@code selectItemDetailsByPackageId} 而不是 C 端那个 {@code selectItemsByPackageId}:
     * 编辑页要回填单位 / 参考范围 / 结果类型,少任何一个保存时都会把原值覆盖成空值
     * (saveGroups 是整体重建,不是增量更新)。
     */
    private List<Map<String, Object>> groupsOf(Long packageId) {
        List<PackageItemDetailVo> items = packageMapper.selectItemDetailsByPackageId(packageId);
        Map<String, List<Map<String, Object>>> grouped = new LinkedHashMap<>();
        for (PackageItemDetailVo item : items) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("itemId", item.getItemId());
            row.put("name", item.getItemName());
            row.put("unit", item.getUnit());
            row.put("refRange", item.getRefRange());
            row.put("resultType", item.getResultType());
            grouped.computeIfAbsent(item.getGroupName(), k -> new ArrayList<>()).add(row);
        }
        List<Map<String, Object>> groups = new ArrayList<>(grouped.size());
        grouped.forEach((name, list) -> {
            Map<String, Object> g = new LinkedHashMap<>();
            g.put("name", name);
            g.put("items", list);
            groups.add(g);
        });
        return groups;
    }
}
