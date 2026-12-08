package com.kangjian.cloud.admin.handler;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.support.AdminCrudHandler;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.product.group.entity.GroupEntity;
import com.kangjian.cloud.product.group.mapper.GroupMapper;
import com.kangjian.cloud.product.item.mapper.ItemMapper;
import com.kangjian.cloud.product.pkg.cache.PackageCacheService;
import com.kangjian.cloud.product.pkg.mapper.PackageItemStateMapper;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * domain = group → pms_group(检查组字典)。
 *
 * <p><b>这是检查组的唯一写入口。</b>套餐只能引用组,不能改组内容 —— 专属组(写时复制)
 * 取消后,组与项成为纯字典,只能在这里维护。
 *
 * <p>前端列:id / name / code / sort / itemCount / packageCount / status
 *
 * <p><b>删除语义</b>:组内检查项随组<b>一键级联逻辑删除</b>(项不能脱离组存在,逐个删没有
 * 额外信息量);但下面两种跨套餐影响仍然拒绝,让人先在套餐里解引用:
 * <ul>
 *   <li>组被套餐引用 → 删掉会让引用它的套餐悄悄少一组;</li>
 *   <li>组内项被别的套餐登记为「加项」→ 加项不要求项所属组在本套餐内,组没被引用
 *       也不代表项没被用,级联删会让那些套餐悄悄少一项。</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GroupAdminHandler extends AdminCrudHandler<GroupEntity> {

    /** pms_group.status:1 启用 / 0 停用 */
    private static final Map<String, Integer> STATUS = dict("启用", 1, "停用", 0);
    private static final Map<Integer, String> STATUS_TEXT = invert(STATUS);

    /** 专属组的 code 前缀:V29 归并后理论上已无存活行,这里只做防御 */
    private static final String OWNED_PREFIX = "PKG";

    private final GroupMapper groupMapper;
    private final ItemMapper itemMapper;
    private final PackageMapper packageMapper;
    private final PackageItemStateMapper packageItemStateMapper;
    /** 改组名 / 停用组会影响所有引用它的套餐详情,必须批量失效缓存 */
    private final PackageCacheService packageCacheService;

    @Override
    public String domain() {
        return "group";
    }

    @Override
    protected String label() {
        return "检查组";
    }

    @Override
    protected BaseMapper<GroupEntity> mapper() {
        return groupMapper;
    }

    @Override
    protected GroupEntity newEntity() {
        return new GroupEntity();
    }

    @Override
    protected Long idOf(GroupEntity entity) {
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
    protected void applyDefaults(GroupEntity entity) {
        entity.setSort(0);
        entity.setStatus(1);
    }

    /** 字典按 sort 升序、同 sort 按 id,运营看到的顺序就是 C 端展示的顺序 */
    @Override
    protected void applyOrder(com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<GroupEntity> wrapper) {
        wrapper.orderByAsc("sort", "id");
    }

    @Override
    protected Map<String, Object> toVO(GroupEntity e) {
        Map<String, Object> r = row();
        r.put("id", e.getId());
        r.put("name", e.getName());
        r.put("code", e.getCode());
        r.put("sort", e.getSort());
        r.put("itemCount", 0);        // fillComputed 覆盖
        r.put("packageCount", 0);     // fillComputed 覆盖
        r.put("status", labelOf(STATUS_TEXT, e.getStatus()));
        r.put("updatedAt", fmt(e.getUpdateTime()));
        return r;
    }

    @Override
    protected void fromDTO(Map<String, Object> dto, GroupEntity entity) {
        String name = text(dto, "name");
        if (name != null) {
            if (!StringUtils.hasText(name)) {
                throw new BizException("检查组名称不能为空");
            }
            if (name.length() > 50) {
                throw new BizException("检查组名称不能超过 50 个字");
            }
            entity.setName(name);
        }
        String code = text(dto, "code");
        if (code != null) {
            entity.setCode(normalizeCode(code));
        }
        Integer sort = intOf(dto, "sort");
        if (sort != null) {
            entity.setSort(sort);
        }
        Integer status = statusCode(text(dto, "status"));
        if (status != null) {
            entity.setStatus(status);
        }
    }

    /**
     * 新增:code 必填且唯一。
     *
     * <p><b>code 撞到已逻辑删除的行时复活它</b>,而不是报错或插新行:
     * {@code uk_group_code} 是唯一键,已删的行仍然占着 code,直接 INSERT 会撞键报 500。
     * 复活还能让「删掉又重建」拿回原来的 id,引用过它的历史数据不会指向空。
     */
    @Override
    protected void beforeInsert(GroupEntity entity, Map<String, Object> dto) {
        if (!StringUtils.hasText(entity.getName())) {
            throw new BizException("检查组名称不能为空");
        }
        String code = entity.getCode();
        if (!StringUtils.hasText(code)) {
            throw new BizException("检查组编码不能为空");
        }
        if (code.toUpperCase(Locale.ROOT).startsWith(OWNED_PREFIX)) {
            throw new BizException("检查组编码不能以 PKG 开头(该前缀保留给历史专属组)");
        }
        GroupEntity existing = groupMapper.selectByCodeIncludingDeleted(code);
        if (existing != null) {
            if (existing.getDeleted() == null || existing.getDeleted() == 0) {
                throw new BizException("检查组编码已存在: " + code);
            }
            // 复活:把已删的那行改回可用,id 保持不变
            log.info("[检查组] 编码 {} 命中已删除的组 id={},复活它", code, existing.getId());
            entity.setId(existing.getId());
        }
    }

    /**
     * 修改:code 改名要重新查唯一性。
     *
     * <p>改 code 会让历史数据对不上,而且 code 是运营识别组的主要依据,
     * 所以这里<b>允许改但会校验冲突</b>。
     */
    @Override
    protected void beforeUpdate(GroupEntity entity, Map<String, Object> dto) {
        if (!StringUtils.hasText(entity.getName())) {
            throw new BizException("检查组名称不能为空");
        }
        String code = entity.getCode();
        if (!StringUtils.hasText(code)) {
            throw new BizException("检查组编码不能为空");
        }
        if (code.toUpperCase(Locale.ROOT).startsWith(OWNED_PREFIX)) {
            throw new BizException("检查组编码不能以 PKG 开头(该前缀保留给历史专属组)");
        }
        GroupEntity other = groupMapper.selectByCodeIncludingDeleted(code);
        if (other != null && !Objects.equals(other.getId(), entity.getId())) {
            throw new BizException("检查组编码已被占用: " + code);
        }
    }

    /** 改组名 / 改排序 / 启停用,都会影响所有引用它的套餐详情 → 批量失效缓存 */
    @Override
    protected void afterUpdate(GroupEntity entity, Map<String, Object> dto) {
        packageCacheService.evictAllAfterCommit();
    }

    @Override
    protected void afterInsert(GroupEntity entity, Map<String, Object> dto) {
        // 新建组还没有套餐引用,但若命中复活,已有套餐可能正引用它 → 同样要失效
        packageCacheService.evictAllAfterCommit();
    }

    /**
     * 删除:组内检查项<b>一键级联删除</b>,但跨套餐影响仍然拦住。
     *
     * <p><b>为什么级联</b>:原先要求「先删光组内项才能删组」,一个有 20 项的组要点 21 次确认,
     * 而这些项只属于这一个组(项不能脱离组存在),逐个删没有任何额外信息量。
     * 现在一次删除把组和组内项一起逻辑删掉 —— 逻辑删不是物理删,历史报告 / 体检记录
     * 关联的行都还在,误删可以靠 DB 恢复。
     *
     * <p><b>为什么仍然拒绝两种情况</b>(它们不是"麻烦",是会静默改掉别的套餐):
     * <ul>
     *   <li>组被套餐引用 → 删掉会让引用它的套餐悄悄少一组;</li>
     *   <li>组内项被别的套餐登记为「加项」→ 加项不要求项所属组在本套餐内,所以组没被引用
     *       也不代表项没被用。级联删会让那些套餐悄悄少一项。</li>
     * </ul>
     * 这两种情况都必须让人先在套餐里解引用,因为「这个套餐到底该不该少一组/少一项」
     * 是业务决定,不是删除操作能替人做的。
     */
    @Override
    protected void beforeDelete(GroupEntity entity) {
        long packageCount = packageMapper.countPackagesUsingGroup(entity.getId());
        if (packageCount > 0) {
            throw new BizException("该检查组仍被 " + packageCount + " 个套餐引用,请先在套餐里取消引用");
        }
        long addCount = packageMapper.countPackagesAddingItemsOfGroup(entity.getId());
        if (addCount > 0) {
            throw new BizException("该检查组下的检查项被 " + addCount + " 个套餐登记为「加项」,"
                    + "请先在套餐里取消这些加项");
        }
    }

    /**
     * 删除后:级联逻辑删掉组内全部检查项,并清理指向它们的项级例外。
     *
     * <p>与 {@code beforeDelete} 同事务({@code AdminCrudHandler#delete} 带
     * {@code @Transactional}),任何一步失败整体回滚,不会留下「组没了项还在」的半成品。
     *
     * <p>清理例外行是必须的:项被逻辑删后不会再出现在任何读路径里,留着例外就是悬空行 ——
     * 既占着 {@code uk_pkg_item},又会让「例外条数」虚高。前面已经拦住了加项场景,
     * 这里清的是历史遗留的悬空行,属于兜底。
     */
    @Override
    protected void afterDelete(GroupEntity entity) {
        Long groupId = entity.getId();
        // 先取 id 再删:删完就查不到了,而清例外需要 item_id
        List<Long> itemIds = itemMapper.selectIdsByGroupId(groupId);
        itemMapper.softDeleteByGroupId(groupId);
        if (!itemIds.isEmpty()) {
            packageItemStateMapper.deleteByItemIds(itemIds);
        }
        packageCacheService.evictAllAfterCommit();
    }

    /**
     * 列表补 itemCount / packageCount。
     *
     * <p>两条 GROUP BY 批量查,不在循环里查库(字典页一页 10~50 个组,
     * 循环查就是 100 条 SQL)。
     */
    @Override
    protected void fillComputed(List<GroupEntity> entities, List<Map<String, Object>> rows) {
        if (entities.isEmpty()) {
            return;
        }
        List<Long> ids = entities.stream().map(GroupEntity::getId).filter(Objects::nonNull).toList();
        Map<Long, Long> itemCounts = toCountMap(itemMapper.countByGroupIds(ids));
        Map<Long, Long> packageCounts = toCountMap(packageMapper.countPackagesUsingGroups(ids));
        for (int i = 0; i < entities.size(); i++) {
            Long id = entities.get(i).getId();
            if (id == null) {
                continue;
            }
            Map<String, Object> r = rows.get(i);
            r.put("itemCount", itemCounts.getOrDefault(id, 0L));
            r.put("packageCount", packageCounts.getOrDefault(id, 0L));
        }
    }

    /** [{groupId, cnt}] → {groupId: cnt};cnt 可能是 Long / Integer / BigDecimal,统一成 Long */
    private static Map<Long, Long> toCountMap(List<Map<String, Object>> rows) {
        Map<Long, Long> map = new LinkedHashMap<>();
        for (Map<String, Object> row : rows == null ? List.<Map<String, Object>>of() : rows) {
            if (row == null) {
                continue;
            }
            Object groupId = row.get("groupId");
            Object cnt = row.get("cnt");
            if (groupId instanceof Number id && cnt instanceof Number n) {
                map.put(id.longValue(), n.longValue());
            }
        }
        return map;
    }

    /** code 统一大写去空格:code 是唯一键,大小写不一致会造成「看起来不同其实撞键」 */
    private static String normalizeCode(String code) {
        return code == null ? null : code.trim().toUpperCase(Locale.ROOT);
    }
}
