package com.kangjian.cloud.admin.handler;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.mapper.AdminReferenceMapper;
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
import com.kangjian.cloud.product.pkg.vo.PackageCountVo;
import com.kangjian.cloud.product.pkg.vo.GroupCodeVo;
import com.kangjian.cloud.product.pkg.vo.PackageItemDetailVo;
import com.kangjian.cloud.product.schedule.service.ScheduleStockService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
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
    /** 删除前的跨表引用校验 + 删除后的级联清理(号源 / 购物车 / 关联表) */
    private final AdminReferenceMapper referenceMapper;
    /** 级联删号源后必须失效 Redis 余量,否则 C 端还能按旧余量约到已删除套餐的号 */
    private final ScheduleStockService scheduleStockService;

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

    /**
     * 删除前:被历史业务数据引用就拒绝。
     *
     * <p>套餐是订单 / 预约 / 报告的引用对象,逻辑删除后这些历史记录的 {@code package_id}
     * 就指向一个「已删除」的行:订单详情里的套餐名会变空、预约单打不开、报告链路查不到套餐。
     * 历史成交不可逆,所以必须让人先想清楚 —— 正确的做法是「下线」(status = 0)而不是删除。
     *
     * <p>号源 / 购物车 / 门店关联 / 组关联不在拒绝范围内:它们是跟着套餐走的配置,
     * 删套餐时级联清掉(见 {@link #afterDelete}),否则运营要手工删几百条号源才能删一个套餐。
     */
    @Override
    protected void beforeDelete(PackageEntity entity) {
        long orderItems = referenceMapper.countOrderItemsByPackage(entity.getId());
        if (orderItems > 0) {
            throw new BizException("该套餐已被 " + orderItems + " 笔订单购买,不能删除;"
                    + "请改为「下线」,下线后用户不能再下单,历史订单不受影响");
        }
        long appointments = referenceMapper.countAppointmentsByPackage(entity.getId());
        if (appointments > 0) {
            throw new BizException("该套餐已有 " + appointments + " 张预约记录,不能删除;"
                    + "请改为「下线」");
        }
    }

    /**
     * 删除后:级联清掉只属于这个套餐的配置数据。
     *
     * <p>号源必须先取 id 再删:删完就查不到了,而 Redis 里的余量要按 id 逐个失效 ——
     * 不失效的话 C 端还能按旧余量约到一个已经不存在的套餐的号。
     *
     * <p>组关联只删关联、绝不删组:组是字典,别的套餐还在引用。
     */
    @Override
    protected void afterDelete(PackageEntity entity) {
        Long packageId = entity.getId();
        List<Long> scheduleIds = referenceMapper.selectScheduleIdsByPackage(packageId);
        referenceMapper.deleteSchedulesByPackage(packageId);
        for (Long scheduleId : scheduleIds == null ? List.<Long>of() : scheduleIds) {
            scheduleStockService.evictAfterCommit(scheduleId);
        }
        referenceMapper.deleteCartsByPackage(packageId);
        referenceMapper.deleteStorePackagesByPackage(packageId);
        referenceMapper.deletePackageGroupLinks(packageId);
        referenceMapper.deleteItemStatesByPackage(packageId);
        packageCacheService.evictDetailAfterCommit(packageId);
    }

    /**
     * 保存套餐引用的检查组:纯引用关系维护。
     *
     * <p><b>套餐不再拥有检查组,只引用。</b>检查组与检查项是字典({@code pms_group} /
     * {@code pms_item}),由 MIS「检查组」字典页维护;套餐与组的差异一律由项级例外
     * ({@link #saveItemStates})表达。
     *
     * <p><b>为什么取消「专属组」</b>:老实现允许在套餐编辑页改检查组内容,后端会把整个组
     * 复制成该套餐私有的副本(code = {@code PKG{packageId}_G{n}})。那是写时复制,
     * 代价是:{@code pms_group} / {@code pms_item} 一张表同时存字典与私有副本两种身份、
     * 只能靠 code 前缀区分;保存逻辑要 240 行「按 code 增量 diff + 复活逻辑删行 +
     * 三级兜底匹配」来防止复制失控;{@code item_id} 随复制漂移,报告链路被迫存名称快照。
     * 存量专属组由 {@code V29__merge_owned_groups.sql} 归并回字典。
     *
     * <p><b>因此本方法只剩三件事</b>:校验引用的组都存在且是公共组 → 补新增关联 →
     * 删本次没点到的关联。不 INSERT / UPDATE 任何 {@code pms_group} / {@code pms_item} 行。
     *
     * <p><b>为什么按 groupId 删关联而不是「全删重建」</b>:{@code pms_package_group} 上的
     * {@code sub_price}(组价)是运营单独配的,全删重建会把它冲成 0;只删真正多余的关联
     * 则保留原值。
     *
     * @param dto 约定:有 {@code groups} 键 → 全量替换引用关系;没有这个键 → 不动
     *            (比如只改上下架 / 改价格时不该动结构)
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

        // ① 解析出本次要引用的组 id(保持前端给的顺序 = 展示顺序)
        Set<Long> wanted = new LinkedHashSet<>();
        for (Object g : groupList) {
            if (!(g instanceof Map<?, ?> group)) {
                throw new BizException("「检查组」格式不正确");
            }
            Long groupId = parseRefId(group.get("groupId"), "检查组 id");
            if (groupId == null) {
                // 老前端可能还在传「新建组」(只有 name + items,没有 groupId)。
                // 专属组已取消,这种请求必须明确报错,而不是静默丢弃 —— 静默丢弃会让
                // 运营以为组建好了,保存完发现套餐里少了一组。
                throw new BizException("套餐只能引用已有的检查组,请先在「检查组」字典页建组,"
                        + "再回到这里勾选引用");
            }
            if (!wanted.add(groupId)) {
                throw new BizException("同一个检查组不能重复引用");
            }
        }

        // ② 校验:组必须存在、未删除、且是公共字典组(不是别家套餐残留的专属组)
        List<Long> wantedIds = new ArrayList<>(wanted);
        if (!wantedIds.isEmpty()) {
            Map<Long, String> codeById = new LinkedHashMap<>();
            List<GroupCodeVo> codes = packageMapper.selectGroupCodes(wantedIds);
            for (GroupCodeVo code : codes == null ? List.<GroupCodeVo>of() : codes) {
                if (code != null && code.getId() != null) {
                    codeById.put(code.getId(), code.getCode());
                }
            }
            for (Long groupId : wantedIds) {
                String code = codeById.get(groupId);
                if (code == null) {
                    throw new BizException("检查组不存在或已删除: " + groupId);
                }
                if (isOwnedCode(code)) {
                    throw new BizException("检查组「" + code + "」是历史专属组副本,不能引用;"
                            + "请改用字典里的公共检查组");
                }
            }
        }

        // ③ 对齐关联:已有关联只改 sort,缺的补 insert,本次没点到的删关联
        Set<Long> linked = new LinkedHashSet<>();
        List<Long> existingLinks = packageMapper.selectPackageGroupIds(packageId);
        if (existingLinks != null) {
            linked.addAll(existingLinks);
        }

        int sort = 0;
        for (Long groupId : wantedIds) {
            sort++;
            if (linked.contains(groupId)) {
                // sub_price 是运营配的组价,这里只动 sort,不能被保存冲成 0
                packageMapper.updateLinkSort(packageId, groupId, sort);
            } else {
                packageMapper.insertPackageGroup(packageId, groupId, sort);
            }
        }

        List<Long> dropLinks = new ArrayList<>();
        for (Long linkedId : linked) {
            if (!wanted.contains(linkedId)) {
                dropLinks.add(linkedId);
            }
        }
        if (!dropLinks.isEmpty()) {
            // 只删关联,绝不删组:组是字典,别的套餐还在引用
            packageMapper.deleteLinksByGroupIds(packageId, dropLinks);
        }
    }

    /** 是否是历史专属组副本的 code(形如 {@code PKG{packageId}_G{n}})。存量已由 V29 归并,这里只做防御 */
    private static boolean isOwnedCode(String code) {
        return code != null && code.toUpperCase(Locale.ROOT).startsWith("PKG");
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
     * 前端回填后再保存就会少一组。组对象里带上 groupId / code,前端按 id 索引。
     *
     * <p><b>为什么用 {@code selectLinkedGroups} 而不是 {@code selectItemDetailsByPackageId}</b>:
     * 后者是 C 端详情那条 SQL,带 {@code g.status = 1 AND i.status = 1} 过滤 —— 字典里被停用的
     * 组/项会整组消失。编辑页拿到少了一组的结构,保存时就把那组的引用删掉了:
     * 运营只是停用一个组,却导致所有引用它的套餐悄悄失去这一组。编辑页必须看到
     * 「本套餐引用了哪些组」的真实全貌,停用状态由界面标出来,而不是从这里消失。
     */
    private List<Map<String, Object>> groupsOf(Long packageId) {
        List<PackageItemDetailVo> items = packageMapper.selectLinkedGroupItems(packageId);
        Map<Long, List<Map<String, Object>>> grouped = new LinkedHashMap<>();
        Map<Long, PackageItemDetailVo> groupMeta = new LinkedHashMap<>();
        for (PackageItemDetailVo item : items == null ? List.<PackageItemDetailVo>of() : items) {
            if (item == null || item.getGroupId() == null) {
                continue;
            }
            groupMeta.putIfAbsent(item.getGroupId(), item);
            if (item.getItemId() == null) {
                continue;   // LEFT JOIN 没配上项的组:只登记组本身
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("itemId", item.getItemId());
            row.put("name", item.getItemName());
            row.put("unit", item.getUnit());
            row.put("refRange", item.getRefRange());
            row.put("resultType", item.getResultType());
            row.put("status", item.getItemStatus());
            grouped.computeIfAbsent(item.getGroupId(), k -> new ArrayList<>()).add(row);
        }
        List<Map<String, Object>> groups = new ArrayList<>(groupMeta.size());
        groupMeta.forEach((groupId, meta) -> {
            Map<String, Object> g = new LinkedHashMap<>();
            g.put("groupId", groupId);
            g.put("code", meta.getGroupCode());
            g.put("name", meta.getGroupName());
            g.put("status", meta.getGroupStatus());
            // 套餐一律只读引用:组内容归「检查组」字典页管,这里全部标只读。
            // 保留 owned 字段是为了老前端不崩(它按 owned === false 渲染只读),
            // 新前端直接按只读处理即可。
            g.put("owned", false);
            g.put("items", grouped.getOrDefault(groupId, List.of()));
            groups.add(g);
        });
        return groups;
    }
}
