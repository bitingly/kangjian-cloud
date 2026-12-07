package com.kangjian.cloud.product.pkg.service;

import com.kangjian.cloud.product.pkg.mapper.PackageItemStateMapper;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.pkg.vo.PackageCountVo;
import com.kangjian.cloud.product.pkg.vo.PackageItemVo;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 列表卡片「X 组 / Y 项」的<b>唯一</b>计数入口。
 *
 * <pre>
 *   无项级例外  →  selectCountsByPackageIds 的聚合结果(一条 SQL,热路径不变)
 *   有项级例外  →  selectItemsByPackageId + PackageItemAssembler 合并后的结果(与详情同一套逻辑)
 * </pre>
 *
 * <p><b>为什么不能只用聚合 SQL</b>:那条 SQL 只认 {@code pms_package_group × pms_item},
 * 完全不知道 {@code pms_package_item_state}。登记了例外之后,列表会显示"2 组 / 6 项",
 * 详情却是"3 组 / 7 项" —— 用户看到的是同一个套餐的两个数字,这是 bug,不是缓存抖动。
 * 聚合 SQL 也没法在 SQL 里补齐例外:合并规则(加项插入位置、组名兜底、脏数据吞掉)
 * 已经在 assembler 里被单测锁死了,再写一份 SQL 版本的规则必然漂移。
 *
 * <p><b>为什么不能全部走 assembler</b>:合并要按套餐逐条查
 * {@code selectItemsByPackageId} + 例外表 + 加项明细,列表一页 20 条就是 60 次查询(N+1),
 * 而存量套餐一个例外都没有。所以只给"登记过例外"的少数套餐付这个代价,
 * 其余套餐继续一条聚合 SQL 算完。
 *
 * <p><b>★ 一致性要求:本类必须与 {@link com.kangjian.cloud.product.pkg.cache.PackageCacheService#loadDetailFromDb}
 * 同口径,否则列表和详情会打架。</b>具体是两条:
 * <ol>
 *   <li><b>分组键</b>:组名 {@code hasText} 为假(null / 空串 / 全空白)时兜底成字面量
 *       {@value #FALLBACK_GROUP_NAME},不是忽略、也不是按 null 单独算一组。
 *       详情页用 {@code StringUtils.hasText(item.getGroupName()) ? ... : "其他"} 分组,
 *       这里的表达式与之逐字相同;</li>
 *   <li><b>合并来源</b>:计数必须基于 {@code assembler.assemble(...)} 的返回值,
 *       不能拿基准项自己算 —— 排除项 / 加项都只体现在合并结果里。</li>
 * </ol>
 * 改动其中任何一处,必须同时改另一处;{@code PackageCountResolverTest} 里有用例盯着这两条。
 *
 * <p><b>依赖方向</b>:resolver → (mapper, assembler);PackageService / AdminPackageHandler → resolver。
 * assembler 只依赖 mapper,不反向依赖 service / cache,所以不会构成循环依赖。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PackageCountResolver {

    /**
     * 组名为空时的兜底分组名。
     *
     * <p>字面量必须与 {@code PackageCacheService#loadDetailFromDb} 里的 {@code "其他"} 完全一致
     * (同一个字符串、同样只对 {@code !hasText} 生效)。详情页这么分组是为了不渲染出没有标题的
     * 折叠面板;两边不一致的直接后果是"null 组名的那一项在详情里算 1 组、在列表里算 0 组或者另算一组"。
     */
    static final String FALLBACK_GROUP_NAME = "其他";

    private final PackageMapper packageMapper;
    private final PackageItemStateMapper stateMapper;
    private final PackageItemAssembler assembler;

    /**
     * 批量解析每个套餐的 groupCount / itemCount。
     *
     * <p>返回的 Map 覆盖入参里的全部套餐:聚合 SQL 没返回的套餐
     * (例如引用的组全被停用 / 逻辑删,SQL 一条行都没有)也会补一条
     * {@code 0 组 / 0 项};有例外的套餐则以合并后的结果为准重新写一条。
     * 调用方拿 {@code counts.get(id)} 为 null 时按 0 处理即可(与改造前的行为一致)。
     *
     * @param packageIds 套餐 id 集合,允许 null / 空 / 含 null(重复 id 会去重)
     * @return packageId → 计数,入参为空时返回空 Map(不打任何 SQL)
     */
    public Map<Long, PackageCountVo> resolve(Collection<Long> packageIds) {
        Set<Long> ids = distinctIds(packageIds);
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }

        // ① 基线:一条 GROUP BY 算完,存量套餐(无例外)直接用它,热路径与改造前完全一致
        Map<Long, PackageCountVo> counts = new LinkedHashMap<>();
        List<PackageCountVo> base = packageMapper.selectCountsByPackageIds(ids);
        if (base != null) {
            for (PackageCountVo row : base) {
                if (row == null || row.getPackageId() == null) {
                    continue;
                }
                // 正常情况下 package_id 是 GROUP BY 键、不会重复;防御性保留第一条
                counts.putIfAbsent(row.getPackageId(), row);
            }
        }

        // ② 哪些套餐登记过项级例外(通常 0~几个)。没登记的不回源明细,避免 N+1
        Set<Long> withStates = distinctIds(stateMapper.selectPackageIdsWithStates(ids));
        if (withStates.isEmpty()) {
            return counts;
        }

        // ③ 有例外的套餐:走 assembler(与详情同一条合并逻辑),用合并后的列表统计
        for (Long packageId : withStates) {
            List<PackageItemVo> baseItems = packageMapper.selectItemsByPackageId(packageId);
            if (baseItems == null) {
                baseItems = List.of();
            }
            List<PackageItemVo> merged = assembler.assemble(packageId, baseItems);
            if (merged == null) {
                merged = List.of();
            }
            int groupCount = groupCountOf(merged);
            // 与详情一致:itemCount 是合并后列表的长度(不是"去重后的项数",也不看 extra 标记)
            int itemCount = merged.size();

            PackageCountVo vo = counts.get(packageId);
            if (vo == null) {
                // 聚合 SQL 没有这一行(套餐没挂组 / 组全失效 / 只有加项)→ 补齐,不能因为 base 缺失就漏掉
                vo = new PackageCountVo();
                vo.setPackageId(packageId);
                counts.put(packageId, vo);
            }
            vo.setGroupCount(groupCount);
            vo.setItemCount(itemCount);
            log.debug("[套餐计数] 套餐 {} 有项级例外,按合并口径统计:{} 组 / {} 项",
                    packageId, groupCount, itemCount);
        }
        return counts;
    }

    /**
     * 合并后列表的分组数。
     *
     * <p><b>这里的分组键必须与 {@code PackageCacheService#loadDetailFromDb} 完全一致</b>:
     * 那条链路是 {@code StringUtils.hasText(groupName) ? groupName : "其他"} 再
     * {@code computeIfAbsent} 分组,{@code groups.size()} 即 groupCount。任何一处改了兜底名或
     * 判空方式,列表与详情就会差 1 组。null 组名<b>不是</b>被忽略,而是统一归到"其他",
     * 所以两个 null 组名 / 空白的项只算 1 组。
     */
    private static int groupCountOf(List<PackageItemVo> items) {
        if (items == null || items.isEmpty()) {
            return 0;
        }
        Set<String> groupNames = new LinkedHashSet<>();
        for (PackageItemVo item : items) {
            if (item == null) {
                // assembler 的合并分支会跳过 null 元素;快路径原样返回时可能带上脏 null,
                // 详情侧的 for 循环遇到 null 会 NPE,这里跳过不影响计数口径
                continue;
            }
            // ★ 与 loadDetailFromDb 第 373-377 行逐字一致的三元表达式
            String groupName = StringUtils.hasText(item.getGroupName())
                    ? item.getGroupName() : FALLBACK_GROUP_NAME;
            groupNames.add(groupName);
        }
        return groupNames.size();
    }

    /** 去重 + 去 null,保持入参顺序(不影响结果,但日志和 SQL 参数好排查) */
    private static Set<Long> distinctIds(Collection<Long> packageIds) {
        if (packageIds == null || packageIds.isEmpty()) {
            return Collections.emptySet();
        }
        Set<Long> ids = new LinkedHashSet<>(packageIds.size());
        for (Long id : packageIds) {
            if (id != null) {
                ids.add(id);
            }
        }
        return ids;
    }
}
