package com.kangjian.cloud.admin.handler;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.support.AdminCrudHandler;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.product.category.entity.CategoryEntity;
import com.kangjian.cloud.product.category.mapper.CategoryMapper;
import com.kangjian.cloud.product.pkg.cache.PackageCacheService;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.entity.PackageItemStateEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageItemStateMapper;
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

    /**
     * 单个套餐项级例外的上限。
     *
     * <p>这是"防止例外泛滥导致模板失效"的护栏,不是技术限制(表能存更多):
     * 项级例外的存在意义是"绝大多数套餐完全跟随检查组,只有极少数确需差异"。
     * 一个套餐有 200 条例外,等于它把自己的项结构又抄了一遍 —— 此时应该给它单独建
     * 检查组(改一次全组生效、也能被别的套餐引用),而不是继续堆例外。
     * 这个数字取 24 项/套餐 的 8 倍多,正常业务(套餐 20~60 项)远够用。
     */
    private static final int MAX_ITEM_STATES = 200;

    private final PackageMapper packageMapper;
    private final CategoryMapper categoryMapper;
    /** 项级例外(pms_package_item_state):套餐对检查项的稀疏差异 */
    private final PackageItemStateMapper packageItemStateMapper;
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
                // 项级例外回显:前端下次打开编辑页要知道哪些项被排除 / 单独加过,否则一保存就被"跟随组"覆盖
                // 没有例外时是空数组(不是 null),前端不用判空
                r.put("itemStates", itemStatesOf(e.getId()));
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
        saveItemStates(entity.getId(), dto);
        packageCacheService.evictDetailAfterCommit(entity.getId());
    }

    /**
     * 修改:同样在落库后重建结构;dto 里没有 groups 就不动(比如只改上下架)。
     *
     * <p>改价格 / 改名字 / 改检查组 / 上下架都会走到这里,所以统一在这里失效详情缓存。
     * 项级例外(dto.itemStates)也在这里落库,与结构重建同一个事务。
     */
    @Override
    protected void afterUpdate(PackageEntity entity, Map<String, Object> dto) {
        saveGroups(entity.getId(), dto);
        saveItemStates(entity.getId(), dto);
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

    /* ==================== 项级例外(可选能力,前端未接时不改变现有行为) ==================== */

    /**
     * 保存项级例外。
     *
     * <p>约定:dto 里有 {@code itemStates} 键 → 全量替换该套餐的例外;没有这个键 → 不碰例外。
     * 前端还没做,所以现在所有保存请求都不会带这个键,行为与改造前完全一致。
     *
     * <p>为什么全量替换(先删光再插)而不是逐条 diff:
     * 例外条数是个位数,全量替换只有 2 条 SQL、不会漏删孤儿行,也不会出现"改了一半"的中间态
     * (整个 afterUpdate 在同一个事务里)。与 {@link #saveGroups} 的重建思路一致。
     *
     * <p>三条校验见 {@link #validateItemStates}。
     */
    private void saveItemStates(Long packageId, Map<String, Object> dto) {
        if (dto == null) {
            return;
        }
        boolean structureRebuilt = dto.get("groups") != null;
        if (!dto.containsKey("itemStates")) {
            // 没传例外:不动。但若本次重建了检查组,旧例外的 item_id 已经随着专属组被删掉
            // (重建 = 删项再插,项 id 每次都变),留着就是指向不存在项的脏行 → 清空。
            if (structureRebuilt) {
                deleteItemStates(packageId);
            }
            return;
        }

        Object raw = dto.get("itemStates");
        if (raw != null && !(raw instanceof List<?>)) {
            throw new BizException("「项级例外」格式不正确");
        }
        List<?> rows = raw == null ? List.of() : (List<?>) raw;
        // 护栏:例外泛滥说明这个套餐已经不该用"引用组"表达差异,应单独建检查组
        if (rows.size() > MAX_ITEM_STATES) {
            throw new BizException("项级例外过多(上限 " + MAX_ITEM_STATES + " 条)，建议为该套餐单独建检查组");
        }

        // ① 解析 + 规则 1(state 只能是 0 / 1)
        //    同一 itemId 重复提交取最后一条:前端按 id 索引,正常不会重复;真重复了也不能
        //    让两条同 item_id 撞 uk_pkg_item 报 SQL 级错误
        Map<Long, Integer> wanted = new LinkedHashMap<>();
        for (Object row : rows) {
            if (!(row instanceof Map<?, ?> map)) {
                throw new BizException("「项级例外」格式不正确");
            }
            Long itemId = parseItemId(map.get("itemId"));
            if (itemId == null) {
                throw new BizException("「项级例外」缺少 itemId");
            }
            wanted.put(itemId, parseItemState(map.get("state")));
        }
        if (wanted.isEmpty()) {
            deleteItemStates(packageId);    // 传空数组 = 清空例外,恢复"完全跟随检查组"
            return;
        }

        validateItemStates(packageId, wanted, structureRebuilt);

        // ④ 全量替换:先删该套餐全部例外,再插新的(与套餐主表 / 结构重建同事务)
        deleteItemStates(packageId);
        for (Map.Entry<Long, Integer> entry : wanted.entrySet()) {
            PackageItemStateEntity row = new PackageItemStateEntity();
            row.setPackageId(packageId);
            row.setItemId(entry.getKey());
            row.setState(entry.getValue());
            // create_time / update_time 由库默认值填,不在这里造时间(避免和库时钟不一致)
            packageItemStateMapper.insert(row);
        }
    }

    /**
     * 三条校验(都在落库前,失败即抛业务异常,事务回滚):
     * <ol>
     *   <li>state 只能是 0 / 1 —— 在解析时拦({@link #parseItemState});</li>
     *   <li>itemId 必须存在于 pms_item(未删除);</li>
     *   <li>state=0 的项,其所属检查组必须在本套餐已引用的检查组里;
     *       state=1 反过来,该组不能已在本套餐里 —— 同一套餐同一项不能既跟随又加项,
     *       唯一索引 uk_pkg_item 只是兜底,这里先给能看懂的提示。</li>
     * </ol>
     *
     * <p>校验用的是"本次保存后"的组关联:saveItemStates 在 saveGroups 之后调用,
     * 此时 pms_package_group 已经是新结构。
     */
    private void validateItemStates(Long packageId, Map<Long, Integer> wanted, boolean structureRebuilt) {
        // 规则 2:pms_item 里真的有这一项
        Map<Long, PackageItemDetailVo> items = new LinkedHashMap<>();
        List<PackageItemDetailVo> found = packageMapper.selectItemDetailsByIds(wanted.keySet());
        if (found != null) {
            for (PackageItemDetailVo item : found) {
                if (item != null && item.getItemId() != null) {
                    items.putIfAbsent(item.getItemId(), item);
                }
            }
        }
        for (Long itemId : wanted.keySet()) {
            if (!items.containsKey(itemId)) {
                // 若本次同时重建了检查组,更常见的原因是前端把"保存前的 itemId"一起传了回来
                // (重建会删旧项、插新项,id 必然变化),把这条提示带上,免得用户对着
                // "检查项不存在" 一头雾水
                throw new BizException("检查项不存在: " + itemId
                        + (structureRebuilt ? "(本次同时重建了检查组,检查项 id 已变化,请先保存结构再设置项级例外)" : ""));
            }
        }

        // 规则 3:排他 / 加项必须落在正确的组上
        Set<Long> referencedGroupIds = new HashSet<>();
        List<Long> linked = packageMapper.selectPackageGroupIds(packageId);
        if (linked != null) {
            referencedGroupIds.addAll(linked);
        }
        for (Map.Entry<Long, Integer> entry : wanted.entrySet()) {
            PackageItemDetailVo item = items.get(entry.getKey());
            boolean followed = item.getGroupId() != null && referencedGroupIds.contains(item.getGroupId());
            if (entry.getValue() == PackageItemStateEntity.STATE_EXCLUDE) {
                if (!followed) {
                    throw new BizException("检查项「" + item.getItemName() + "」所属的检查组不在本套餐内，请先引用该检查组");
                }
            } else if (followed) {
                throw new BizException("检查项「" + item.getItemName() + "」已在套餐跟随的检查组里，不能重复登记为加项"
                        + "(要排除请用 state=0)");
            }
        }
    }

    /** 删该套餐全部例外行。全量替换 / 结构重建后清理都走它 */
    private void deleteItemStates(Long packageId) {
        packageItemStateMapper.delete(new LambdaQueryWrapper<PackageItemStateEntity>()
                .eq(PackageItemStateEntity::getPackageId, packageId));
    }

    /**
     * 例外回显:[{itemId, state}]。没有例外返回空数组(null 会让前端多写一层判空)。
     * 按 itemId 升序,输出稳定,便于前端按 id 建 map。
     */
    private List<Map<String, Object>> itemStatesOf(Long packageId) {
        List<PackageItemStateEntity> states = packageItemStateMapper.selectList(
                new LambdaQueryWrapper<PackageItemStateEntity>()
                        .eq(PackageItemStateEntity::getPackageId, packageId)
                        .orderByAsc(PackageItemStateEntity::getItemId));
        if (states == null || states.isEmpty()) {
            return Collections.emptyList();
        }
        List<Map<String, Object>> rows = new ArrayList<>(states.size());
        for (PackageItemStateEntity state : states) {
            if (state == null || state.getItemId() == null || state.getState() == null) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("itemId", state.getItemId());
            row.put("state", state.getState());
            rows.add(row);
        }
        return rows;
    }

    /** itemId 允许是数字或数字字符串(前端 input 偶尔给字符串);非数字直接报错 */
    private static Long parseItemId(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return Long.valueOf(text);
        } catch (NumberFormatException e) {
            throw new BizException("「项级例外」的 itemId 不是数字: " + text);
        }
    }

    /**
     * 规则 1:state 只接受 0 / 1。
     *
     * <p>不做"就近兜底"(比如把 2 当 1):状态错了的后果是"该查的项被排除"或"不该加的项被加上",
     * 都直接影响体检内容,必须让调用方改对,而不是猜它的意思。
     */
    private static int parseItemState(Object value) {
        Integer state = null;
        if (value instanceof Number number) {
            state = number.intValue();
        } else if (value != null) {
            String text = String.valueOf(value).trim();
            if ("0".equals(text) || "1".equals(text)) {
                state = Integer.valueOf(text);
            }
        }
        if (state == null || (state != 0 && state != 1)) {
            throw new BizException("项级例外状态只能是 0(排除) 或 1(加项)");
        }
        return state;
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
