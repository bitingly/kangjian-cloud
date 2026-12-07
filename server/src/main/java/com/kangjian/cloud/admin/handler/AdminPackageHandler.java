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
import com.kangjian.cloud.product.pkg.service.PackageCountResolver;
import com.kangjian.cloud.product.pkg.vo.OwnedStructureRow;
import com.kangjian.cloud.product.pkg.vo.PackageCountVo;
import com.kangjian.cloud.product.pkg.vo.GroupCodeVo;
import com.kangjian.cloud.product.pkg.vo.PackageItemDetailVo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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
 * groupCount / itemCount 统一由 {@link PackageCountResolver} 算:无项级例外时是
 * pms_package_group × pms_item 的聚合 SQL,有例外时是合并后的口径(与 C 端详情一致),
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
     * 列表卡片「X 组 / Y 项」的唯一计数入口:有项级例外的套餐按合并后口径算,
     * 与 C 端详情页同一套逻辑;无例外的仍走聚合 SQL(热路径不变)。
     */
    private final PackageCountResolver packageCountResolver;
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
        boolean single = entities.size() == 1;
        // 两种口径,按场景选:
        //   列表 → 合并口径(项级例外算进去),与 C 端列表 / C 端详情完全一致;
        //   单条(编辑页) → 基线口径,因为下面返回的 groups 是 groupsOf() 的【基线结构】,
        //                 例外单独放在 itemStates 里回显。若这里用合并计数,
        //                 编辑页就会出现"右上角 5 项、下面列 6 行"的自相矛盾。
        Map<Long, PackageCountVo> counts;
        if (single) {
            counts = ids.isEmpty() ? Collections.emptyMap()
                    : packageMapper.selectCountsByPackageIds(ids).stream()
                    .collect(Collectors.toMap(PackageCountVo::getPackageId, c -> c, (a, b) -> a));
        } else {
            counts = packageCountResolver.resolve(ids);
        }

        // 详情(单条)才拼检查项结构,列表只给组数/项数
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
     * 修改:落库后按 code 增量更新结构;dto 里没有 groups 就不动(比如只改上下架)。
     *
     * <p>改价格 / 改名字 / 改检查组 / 上下架都会走到这里,所以统一在这里失效详情缓存。
     * 项级例外(dto.itemStates)也在这里落库,与结构同一个事务。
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
     * 保存套餐的检查组 / 检查项结构:按 code 增量 diff,id 不再漂移。
     *
     * <p><b>为什么不再"全删重建"</b>:老实现每次保存都把专属组和项物理删掉重插,
     * 于是 {@code pms_item.id} 每次保存都变,指向 item_id 的
     * {@code pms_package_item_state}(项级例外)随之失效 —— 前端只能"先存结构、再存例外"两步走。
     * 现在按 code 对齐:
     * <ul>
     *   <li>组 code = {@code PKG{packageId}_G{n}},项 code = 组 code + {@code _I{m}};</li>
     *   <li>code 相同 → 原地 UPDATE(名字 / 单位 / 参考范围 / 排序),id 不变;</li>
     *   <li>code 没有 → INSERT(新组 / 新项),只有它们拿到新 id;</li>
     *   <li>库里有、本次没点到 → 逻辑删({@code deleted = 1}),不物理删;</li>
     *   <li>共享组(code 不以 {@code PKG{packageId}_G} 开头)只保留关联,绝不改、绝不删。</li>
     * </ul>
     *
     * <p><b>为什么查询要把已逻辑删除的行也带回来</b>:{@code pms_group.code} /
     * {@code pms_item.code} 上有唯一键,逻辑删的行仍然占着 code。
     * 同一位置再次出现时先认出同 code 的旧行、原地复活它,才不会 INSERT 撞唯一键;
     * 顺带的好处是"删掉又在原位置加回来"能拿回原来的 id。
     *
     * <p><b>为什么不能再用 {@code deletePackageGroupLinks(packageId)}</b>:它按套餐全删,
     * 会把共享组的关联一起删掉;而重建只 insert dto 里的组,共享组就从本套餐消失了。
     * 这里只按"本次真的删掉的专属组 id"删关联。
     *
     * <p><b>项级例外的清理</b>:项 / 组被逻辑删后,按 item_id 批量删掉例外行
     * ({@link PackageItemStateMapper#deleteByItemIds}),避免悬空例外。
     * 仍然存活的行 id 没变,例外继续有效 —— 这正是"稳定 id"要达到的效果。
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

        String codePrefix = "PKG" + packageId + "_G";

        // ① 一次取回本套餐的专属组 + 项(含已逻辑删除的,见方法注释),按 code 建索引
        List<OwnedStructureRow> existing =
                packageMapper.selectOwnedStructure(packageId, ownedCodePattern(codePrefix));
        Map<String, OwnedStructureRow> groupByCode = new LinkedHashMap<>();
        Map<Long, List<OwnedStructureRow>> itemsByGroupId = new LinkedHashMap<>();
        for (OwnedStructureRow row : existing == null ? List.<OwnedStructureRow>of() : existing) {
            if (row == null || row.getGroupId() == null) {
                continue;
            }
            // LEFT JOIN 下同一个组会出现 N 行(每项一行),组只留第一份
            if (row.getGroupCode() != null && !groupByCode.containsKey(row.getGroupCode())) {
                groupByCode.put(row.getGroupCode(), row);
            }
            if (row.getItemId() != null) {
                itemsByGroupId.computeIfAbsent(row.getGroupId(), k -> new ArrayList<>()).add(row);
            }
        }

        // 现有组关联:决定"更新排序"还是"新建关联"
        Set<Long> linkedGroupIds = new HashSet<>();
        List<Long> linked = packageMapper.selectPackageGroupIds(packageId);
        if (linked != null) {
            linkedGroupIds.addAll(linked);
        }

        // 专属组 id 集合:能改内容的只有它们;剩下的关联一律是共享组
        Map<Long, OwnedStructureRow> ownedByGroupId = new LinkedHashMap<>();
        for (OwnedStructureRow row : groupByCode.values()) {
            ownedByGroupId.put(row.getGroupId(), row);
        }
        Set<Long> sharedLinkedGroupIds = new LinkedHashSet<>(linkedGroupIds);
        sharedLinkedGroupIds.removeAll(ownedByGroupId.keySet());
        // 新建专属组的序号从"现有最大序号 + 1"开始,不跟位置号(理由见下面 insert 处注释)
        int nextOwnedSeq = maxOwnedSeq(groupByCode.keySet(), codePrefix);

        Set<Long> seenGroupIds = new HashSet<>();
        Set<Long> seenItemIds = new HashSet<>();
        Set<Long> removedItemIds = new LinkedHashSet<>();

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

            // ① 共享组:只能引用。改内容会波及所有引用它的套餐,所以在套餐编辑页里
            //    既不改它的名字/项,也不许"顺手"把它的内容复制成专属组(那会造成套餐内
            //    同一批检查项出现两份:一份跟随共享组、一份是专属副本)。
            Long wantedGroupId = parseRefId(group.get("groupId"), "检查组 id");
            if (wantedGroupId != null && sharedLinkedGroupIds.contains(wantedGroupId)) {
                packageMapper.updateLinkSort(packageId, wantedGroupId, groupIndex);
                seenGroupIds.add(wantedGroupId);
                continue;
            }

            // ② 专属组:先按 groupId 认(重排序也能对上),再按 code 认,都没有才是新建
            OwnedStructureRow oldGroup = wantedGroupId == null ? null : ownedByGroupId.get(wantedGroupId);
            if (oldGroup == null) {
                String codeInDto = clean(group.get("code"), 50, "检查组编码");
                if (!codeInDto.isEmpty()) {
                    oldGroup = groupByCode.get(codeInDto);
                }
            }
            String groupCode;
            Long groupId;
            if (oldGroup != null) {
                groupId = oldGroup.getGroupId();
                groupCode = oldGroup.getGroupCode();
                packageMapper.updateGroup(groupId, groupName, groupIndex);
            } else {
                // 新组 code 取"现有最大序号 + 1"而不是当前位置号:位置会随重排序变化,
                // 用位置号可能撞上"库里已有但本组没匹配上"的 code(pms_group.code 有唯一键)。
                groupCode = codePrefix + (++nextOwnedSeq);
                packageMapper.insertGroup(groupName, groupCode, groupIndex);
                // 事务内是同一个连接,紧跟 insert 取 LAST_INSERT_ID() 拿到刚建的组 id
                groupId = packageMapper.lastInsertId();
                if (groupId == null) {
                    throw new BizException("检查组保存失败,请重试");
                }
            }
            seenGroupIds.add(groupId);

            // ② 关联:有就只改 sort(sub_price 是运营配的价,不能被保存冲成 0),没有才 insert
            if (linkedGroupIds.contains(groupId)) {
                packageMapper.updateLinkSort(packageId, groupId, groupIndex);
            } else {
                packageMapper.insertPackageGroup(packageId, groupId, groupIndex);
                linkedGroupIds.add(groupId);
            }

            List<OwnedStructureRow> oldItems = itemsByGroupId.getOrDefault(groupId, List.of());
            Map<String, OwnedStructureRow> itemByCode = new LinkedHashMap<>();
            Map<String, OwnedStructureRow> itemByName = new LinkedHashMap<>();
            for (OwnedStructureRow row : oldItems) {
                if (row.getItemId() == null) {
                    continue;
                }
                if (row.getItemCode() != null && !row.getItemCode().isBlank()) {
                    itemByCode.putIfAbsent(row.getItemCode(), row);
                } else if (!isDeleted(row.getItemDeleted()) && row.getItemName() != null) {
                    // 历史脏数据:code 为 NULL / 空 → 同一组内按 name 对齐一次,匹配上就补写 code
                    itemByName.putIfAbsent(row.getItemName(), row);
                }
            }

            int itemIndex = 0;
            for (Map<?, ?> item : validItems) {
                itemIndex++;
                String itemName = clean(item.get("name"), 100, "检查项名称");
                String unit = clean(item.get("unit"), 20, "单位");
                String refRange = clean(item.get("refRange"), 100, "参考范围");
                int resultType = parseResultType(item.get("resultType"));
                String itemCode = groupCode + "_I" + itemIndex;

                // 匹配优先级:itemId(前端回传的稳定身份,重排序/插删都能对上)
                //            → item code → 组内 name 兜底(历史空 code 的脏数据)
                Long wantedItemId = parseRefId(item.get("itemId"), "检查项 id");
                OwnedStructureRow matched = null;
                if (wantedItemId != null) {
                    for (OwnedStructureRow row : oldItems) {
                        if (wantedItemId.equals(row.getItemId())) {
                            matched = row;
                            break;
                        }
                    }
                }
                if (matched == null) {
                    matched = itemByCode.get(itemCode);
                }
                if (matched == null) {
                    matched = itemByName.get(itemName);
                }
                if (matched != null) {
                    // code 保持原值:item_code 有唯一键,把 A 的 code 改成 B 的 code 会撞键。
                    // 只有历史空 code 的行才补写(补写用的是它当前的位置 code)。
                    String keepCode = matched.getItemCode() == null || matched.getItemCode().isBlank()
                            ? itemCode : matched.getItemCode();
                    packageMapper.updateItem(matched.getItemId(), itemName, keepCode,
                            unit, refRange, resultType, itemIndex);
                    seenItemIds.add(matched.getItemId());
                } else {
                    packageMapper.insertItem(groupId, itemName, itemCode,
                            unit, refRange, resultType, itemIndex);
                }
            }

            // ③ 本组下这次没出现的旧项 → 逻辑删,并记下 id 用于清理悬空例外
            for (OwnedStructureRow row : oldItems) {
                if (row.getItemId() != null
                        && !isDeleted(row.getItemDeleted())
                        && !seenItemIds.contains(row.getItemId())) {
                    removedItemIds.add(row.getItemId());
                }
            }
        }

        // ④ 本次没覆盖到的专属组(索引比 dto 大的,或早已被删的)→ 整组逻辑删
        List<Long> removedGroupIds = new ArrayList<>();
        for (OwnedStructureRow group : groupByCode.values()) {
            Long groupId = group.getGroupId();
            if (seenGroupIds.contains(groupId) || isDeleted(group.getGroupDeleted())) {
                continue;   // 已删除的组上次就清过了,不用每次保存都再写一遍
            }
            removedGroupIds.add(groupId);
            for (OwnedStructureRow row : itemsByGroupId.getOrDefault(groupId, List.of())) {
                if (row.getItemId() != null && !isDeleted(row.getItemDeleted())) {
                    removedItemIds.add(row.getItemId());
                }
            }
        }

        // ⑤ 落库:先项后组(组行要留着,下次同位置还能按 code 复用),再清悬空例外。
        //    ★ 全程只删"本套餐专属组"的关联;共享组的 pms_package_group 一行不动
        if (!removedItemIds.isEmpty()) {
            packageMapper.softDeleteItemsByIds(removedItemIds);
            packageItemStateMapper.deleteByItemIds(removedItemIds);
        }
        if (!removedGroupIds.isEmpty()) {
            packageMapper.deleteLinksByGroupIds(packageId, removedGroupIds);
            packageMapper.softDeleteGroupsByIds(removedGroupIds);
        }

        // ⑥ 共享组「取消引用」:本次 dto 里没出现的共享组,把关联删掉。
        //    没有这一步的话,编辑页把某个共享组删掉、保存后它又回来了(以前根本没有出口)。
        //    只删关联不删组:组是共享的,别的套餐还在用。
        List<Long> dropSharedLinks = new ArrayList<>();
        for (Long sharedGroupId : sharedLinkedGroupIds) {
            if (!seenGroupIds.contains(sharedGroupId)) {
                dropSharedLinks.add(sharedGroupId);
            }
        }
        if (!dropSharedLinks.isEmpty()) {
            packageMapper.deleteLinksByGroupIds(packageId, dropSharedLinks);
        }
    }

    /**
     * 把组 code 前缀转成 LIKE 模式,例如 {@code PKG10_G} → {@code PKG10!_G%}。
     *
     * <p>{@code _} 是 LIKE 的单字符通配符,不转义的话 {@code PKG1_G%} 会连 {@code PKG1xG...}
     * 一起匹配;{@code %} / {@code !} 也一并转义,拼出来的模式只认字面前缀。
     * ESCAPE 字符在 Mapper 的 SQL 里固定写成 {@code '!'}。
     */
    private static String ownedCodePattern(String codePrefix) {
        return codePrefix
                .replace("!", "!!")
                .replace("_", "!_")
                .replace("%", "!%") + "%";
    }

    /** deleted 是 TINYINT:null(空组的 LEFT JOIN 项列)按"未删除"处理 */
    private static boolean isDeleted(Integer deleted) {
        return deleted != null && deleted != 0;
    }

    /**
     * 现有专属组 code 里的最大序号,用于给新建组分配 code。
     *
     * <p>例如已有 {@code PKG10_G1}、{@code PKG10_G3}(G2 被删过),返回 3,下个新组是 {@code PKG10_G4}。
     * 用"最大序号 + 1"而不是"当前 dto 里的位置号":位置号会随重排序/删组变化,
     * 撞上库里仍占着该 code 的行(pms_group.code 有唯一键)就会插入失败。
     */
    private static int maxOwnedSeq(Collection<String> codes, String codePrefix) {
        int max = 0;
        if (codes == null) {
            return max;
        }
        for (String code : codes) {
            if (code == null || !code.startsWith(codePrefix)) {
                continue;
            }
            try {
                int seq = Integer.parseInt(code.substring(codePrefix.length()));
                if (seq > max) {
                    max = seq;
                }
            } catch (NumberFormatException ignored) {
                // 不符合 PKG{id}_G{n} 形态的 code:不参与序号计算,不影响正确性
            }
        }
        return max;
    }

    /* ==================== 项级例外(可选能力,前端未接时不改变现有行为) ==================== */

    /**
     * 保存项级例外。
     *
     * <p>约定:dto 里有 {@code itemStates} 键 → 全量替换该套餐的例外;没有这个键 → 不碰例外。
     * MIS 套餐编辑页已接入:勾选「本套餐不查」= state 0,「额外加项」= state 1,与 groups 同一次请求提交。
     *
     * <p>为什么没有 itemStates 时什么都不做(改造前会清空):{@link #saveGroups} 现在是按 code
     * 增量 diff,存活项的 id 不会变,旧例外仍然指向存在的项 —— 没理由清掉用户的配置。
     * 真正被删掉的项,saveGroups 已经按 item_id 清过例外了,不会留下悬空行。
     *
     * <p>为什么例外本身仍用全量替换(先删光再插)而不是逐条 diff:
     * 例外条数是个位数,全量替换只有 2 条 SQL、不会漏删孤儿行,也不会出现"改了一半"的中间态
     * (整个 afterUpdate 在同一个事务里)。
     *
     * <p>三条校验见 {@link #validateItemStates}。
     */
    private void saveItemStates(Long packageId, Map<String, Object> dto) {
        if (dto == null) {
            return;
        }
        if (!dto.containsKey("itemStates")) {
            // 没传例外:不动(结构保存不会让存活项的 id 失效,被删项的例外由 saveGroups 清)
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

        validateItemStates(packageId, wanted);

        // ④ 全量替换:先删该套餐全部例外,再插新的(与套餐主表 / 结构同事务)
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
     *
     * <p>为什么不再区分"本次是否重建了结构":saveGroups 改成按 code 增量 diff 后,
     * 没被删掉的项 id 不会变,不再存在"重建导致 id 全变"这件事。
     * 只有真正新增的项才有新 id,而它们本来就还没被提交进 itemStates
     * (前端读到的是保存前的结构),报"检查项不存在"就足够说明问题,不需要额外提示。
     */
    private void validateItemStates(Long packageId, Map<Long, Integer> wanted) {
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
                throw new BizException("检查项不存在: " + itemId);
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

    /** 删该套餐全部例外行(只有"全量替换"和"传空数组清空"会走它) */
    private void deleteItemStates(Long packageId) {
        packageItemStateMapper.delete(new LambdaQueryWrapper<PackageItemStateEntity>()
                .eq(PackageItemStateEntity::getPackageId, packageId));
    }

    /**
     * 例外回显:[{itemId, state, itemName, unit, refRange, groupName, groupId, missing}]。
     * 没有例外返回空数组(null 会让前端多写一层判空)。按 itemId 升序,输出稳定。
     *
     * <p>为什么要补明细:编辑页要把 state=1 的「额外加项」列成表格(名字 / 单位 /
     * 参考范围 / 所属组)让用户能删,只给 itemId 的话界面只能显示一串数字;
     * state=0 也要能让人看懂被排除的是哪一项。
     *
     * <p>明细用 {@link PackageMapper#selectItemDetailsByIds} 按 itemId 一次批量取,
     * 不在循环里逐条查(N+1);例外条数本来就是个位数,一次 IN 查询足够。
     *
     * <p>字典里查不到的项(检查项已被删、或历史脏数据)不能让编辑页直接打不开:
     * 给 {@code missing=true}、其余字段 null,由前端标红提示用户移除这一条例外。
     */
    private List<Map<String, Object>> itemStatesOf(Long packageId) {
        List<PackageItemStateEntity> states = packageItemStateMapper.selectList(
                new LambdaQueryWrapper<PackageItemStateEntity>()
                        .eq(PackageItemStateEntity::getPackageId, packageId)
                        .orderByAsc(PackageItemStateEntity::getItemId));
        if (states == null || states.isEmpty()) {
            return Collections.emptyList();
        }

        // 先筛出能用的行并收集 itemId,再决定是否查明细(没有可用行就一条 SQL 都不打)
        List<PackageItemStateEntity> valid = new ArrayList<>(states.size());
        Set<Long> itemIds = new LinkedHashSet<>();
        for (PackageItemStateEntity state : states) {
            if (state == null || state.getItemId() == null || state.getState() == null) {
                continue;
            }
            valid.add(state);
            itemIds.add(state.getItemId());
        }
        if (valid.isEmpty()) {
            return Collections.emptyList();
        }

        Map<Long, PackageItemDetailVo> details = new LinkedHashMap<>();
        List<PackageItemDetailVo> found = packageMapper.selectItemDetailsByIds(itemIds);
        if (found != null) {
            for (PackageItemDetailVo item : found) {
                if (item != null && item.getItemId() != null) {
                    details.putIfAbsent(item.getItemId(), item);
                }
            }
        }

        List<Map<String, Object>> rows = new ArrayList<>(valid.size());
        for (PackageItemStateEntity state : valid) {
            PackageItemDetailVo detail = details.get(state.getItemId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("itemId", state.getItemId());
            row.put("state", state.getState());
            // 查不到 = 这一项已经不在检查项库(被删),字段给 null 而不是抛异常:
            // 编辑页要能把它显示出来让用户删掉这条例外
            row.put("itemName", detail == null ? null : detail.getItemName());
            row.put("unit", detail == null ? null : detail.getUnit());
            row.put("refRange", detail == null ? null : detail.getRefRange());
            row.put("groupName", detail == null ? null : detail.getGroupName());
            row.put("groupId", detail == null ? null : detail.getGroupId());
            row.put("missing", detail == null);
            rows.add(row);
        }
        return rows;
    }

    /** itemId 允许是数字或数字字符串(前端 input 偶尔给字符串);非数字直接报错 */
    /**
     * 解析组 / 项的 id 字段。非法值按字段名报错 —— 不要复用 {@link #parseItemId} 的文案,
     * 否则 groupId 写错会报「项级例外的 itemId 不是数字」,定位到错的地方。
     */
    private static Long parseRefId(Object value, String fieldLabel) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            throw new BizException(fieldLabel + "不是数字: " + text);
        }
    }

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
     * (saveGroups 现在是按 code 增量 UPDATE,不再是"删掉重插")。
     *
     * <p>按 {@code group_id} 分组而不是按组名:两个组可以同名,按名字分会把它们并成一个,
     * 前端回填后再保存就会少一组(保存按位置 / code 对齐)。组对象里带上 groupId,
     * 前端想按 id 索引也有得用;老前端只读 name / items,多一个字段不破坏兼容。
     */
    private List<Map<String, Object>> groupsOf(Long packageId) {
        List<PackageItemDetailVo> items = packageMapper.selectItemDetailsByPackageId(packageId);
        Map<Long, List<Map<String, Object>>> grouped = new LinkedHashMap<>();
        Map<Long, String> groupNames = new LinkedHashMap<>();
        for (PackageItemDetailVo item : items) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("itemId", item.getItemId());
            row.put("name", item.getItemName());
            row.put("unit", item.getUnit());
            row.put("refRange", item.getRefRange());
            row.put("resultType", item.getResultType());
            grouped.computeIfAbsent(item.getGroupId(), k -> new ArrayList<>()).add(row);
            groupNames.putIfAbsent(item.getGroupId(), item.getGroupName());
        }
        List<Map<String, Object>> groups = new ArrayList<>(grouped.size());
        // 共享组 / 专属组:前端据此把共享组渲染成只读。
        // 不标记的话,用户在套餐编辑页改共享组的检查项,保存后后端按设计忽略,
        // 内容等于凭空消失 —— 与其静默丢弃,不如让界面一开始就不可编辑。
        Map<Long, String> codeById = new LinkedHashMap<>();
        List<Long> linkedIds = packageMapper.selectPackageGroupIds(packageId);
        List<GroupCodeVo> codes = linkedIds == null || linkedIds.isEmpty()
                ? List.of() : packageMapper.selectGroupCodes(linkedIds);
        for (GroupCodeVo code : codes == null ? List.<GroupCodeVo>of() : codes) {
            if (code != null && code.getId() != null) {
                codeById.put(code.getId(), code.getCode());
            }
        }
        String ownedPrefix = "PKG" + packageId + "_G";
        grouped.forEach((groupId, list) -> {
            Map<String, Object> g = new LinkedHashMap<>();
            String code = codeById.get(groupId);
            g.put("groupId", groupId);
            g.put("code", code);
            g.put("owned", code != null && code.startsWith(ownedPrefix));
            g.put("name", groupNames.get(groupId));
            g.put("items", list);
            groups.add(g);
        });
        return groups;
    }
}
