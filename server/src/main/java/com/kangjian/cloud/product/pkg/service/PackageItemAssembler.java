package com.kangjian.cloud.product.pkg.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.kangjian.cloud.product.pkg.entity.PackageItemStateEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageItemStateMapper;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.pkg.vo.PackageItemDetailVo;
import com.kangjian.cloud.product.pkg.vo.PackageItemVo;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 基准项(来自引用检查组)+ 例外(排除 / 加项)→ 套餐实际包含的检查项。
 *
 * <pre>
 *   基准    pms_package_group → pms_group → pms_item     「套餐跟随检查组」
 *   例外    pms_package_item_state(package_id, item_id, state)
 *   结果    state=0 剔除 / state=1 补入(独占加项)
 * </pre>
 *
 * <p>为什么把合并放在 Java 而不是一条 LEFT JOIN:
 * <ul>
 *   <li>C 端详情那条 SQL({@code selectItemsByPackageId})已经被详情缓存和报告生成共用,
 *       往里塞 JOIN 要同时评估两条链路;合并放 Java,SQL 一行不动,零回归风险。</li>
 *   <li>顺序规则("加项插到所属组末尾,没有该组则追加到尾部")用 SQL 表达会变成
 *       两个 UNION + 排序键运算,既难读也难测;这里一个方法 + 单测就锁住了。</li>
 * </ul>
 *
 * <p><b>零开销路径</b>:套餐没有登记过例外时(现存 13 个套餐全是这种)直接返回入参列表,
 * 不查项 id、不建临时集合 → C 端详情输出与改造前逐字节一致。
 *
 * <p><b>容错</b>:组装侧永不抛业务异常。例外里出现已删除 / 不存在的 itemId、
 * 或加项查不到元数据,一律"忽略这一条例外"——C 端详情不能因为一条脏数据 500。
 * 该拦的错在保存侧拦(见 {@code AdminPackageHandler#saveItemStates})。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PackageItemAssembler {

    private final PackageItemStateMapper packageItemStateMapper;
    private final PackageMapper packageMapper;

    /**
     * 合并。
     *
     * @param packageId 套餐 id
     * @param baseItems 基准项(按检查组顺序的原始列表,可能为空,可能不含 itemId)
     * @return 合并后的列表;无例外 / 无基准项时原样返回入参(同一个 List 实例)
     */
    public List<PackageItemVo> assemble(Long packageId, List<PackageItemVo> baseItems) {
        // 快路径:没有基准项(套餐没配检查组)或没给套餐 id → 无需查例外
        if (packageId == null || baseItems == null || baseItems.isEmpty()) {
            return baseItems == null ? List.of() : baseItems;
        }

        List<PackageItemStateEntity> states = loadStates(packageId);
        if (states.isEmpty()) {
            // 绝大多数套餐走这里:只多了一次"按套餐查例外"的主键/索引查询,
            // 不查项明细、不建临时集合,返回的还是入参那个 List 实例
            return baseItems;
        }

        // item_id → state。唯一索引 uk_pkg_item 保证一项一条;防御性取第一条
        Map<Long, Integer> stateByItemId = new LinkedHashMap<>();
        for (PackageItemStateEntity state : states) {
            if (state == null || state.getItemId() == null || state.getState() == null) {
                continue;
            }
            stateByItemId.putIfAbsent(state.getItemId(), state.getState());
        }
        if (stateByItemId.isEmpty()) {
            return baseItems;
        }

        // 基准项来自 C 端那条 SQL,不带 id;例外要按 id 匹配,这里先回填
        fillItemIds(packageId, baseItems);

        List<PackageItemVo> merged = new ArrayList<>(baseItems.size() + 4);
        Set<Long> presentIds = new HashSet<>();
        for (PackageItemVo item : baseItems) {
            if (item == null) {
                continue;
            }
            Long itemId = item.getItemId();
            Integer state = itemId == null ? null : stateByItemId.get(itemId);
            if (state != null && state == PackageItemStateEntity.STATE_EXCLUDE) {
                continue;       // state=0:本套餐不查该项
            }
            if (itemId != null) {
                presentIds.add(itemId);
            }
            merged.add(item);
        }

        // state=1 且基准里没有 → 独占加项。基准里已经有的(保存侧本应拦住)按跟随项原样保留,
        // 不再补一遍,否则 C 端会出现同名重复项。
        List<Long> extraIds = new ArrayList<>();
        for (Map.Entry<Long, Integer> entry : stateByItemId.entrySet()) {
            if (entry.getValue() == null || entry.getValue() != PackageItemStateEntity.STATE_INCLUDE) {
                continue;
            }
            if (!presentIds.contains(entry.getKey())) {
                extraIds.add(entry.getKey());
            }
        }
        if (!extraIds.isEmpty()) {
            appendExtras(merged, extraIds);
        }
        return merged;
    }

    /* ==================== 内部 ==================== */

    /** 读该套餐的例外行。查不到(表刚建好 / 套餐没登记)返回空列表,让调用方走快路径 */
    private List<PackageItemStateEntity> loadStates(Long packageId) {
        List<PackageItemStateEntity> states = packageItemStateMapper.selectList(
                new LambdaQueryWrapper<PackageItemStateEntity>()
                        .eq(PackageItemStateEntity::getPackageId, packageId));
        return states == null ? List.of() : states;
    }

    /**
     * 给基准项补 itemId。
     *
     * <p>用一个"等价查询"取 id:{@code selectItemDetailsByPackageId} 与基准查询
     * {@code selectItemsByPackageId} 的 JOIN / WHERE 完全一致(同一条两跳链、同样的
     * deleted / status 过滤),只是投影和排序不同 → 两边的 (组名, 项名) 多重集合相同。
     * 按 (组名, 项名) 分桶、桶内按出现顺序配对,就能把 id 精确贴回去,不受排序差异影响
     * (基准按 g.sort, i.id;明细按 g.sort, g.id, i.sort, i.id)。
     *
     * <p>为什么不直接给 {@code selectItemsByPackageId} 加一列 i.id:那条 SQL 同时喂着
     * 详情缓存和报告生成,改它要连带评估报告链路;而现在这个回填只在"该套餐有例外"
     * 时才发生一次,存量套餐一次都不查。
     *
     * <p>配对失败的项保持 itemId = null:它匹配不上任何例外,按"跟随"处理(宁可多展示一项,
     * 也不因为查不到 id 把项吞掉)。
     */
    private void fillItemIds(Long packageId, List<PackageItemVo> baseItems) {
        boolean missing = false;
        for (PackageItemVo item : baseItems) {
            if (item != null && item.getItemId() == null) {
                missing = true;
                break;
            }
        }
        if (!missing) {
            return;     // 调用方已经贴好 id(单测、或将来 C 端 SQL 补了 id)
        }
        List<PackageItemDetailVo> details = packageMapper.selectItemDetailsByPackageId(packageId);
        if (details == null || details.isEmpty()) {
            log.warn("[套餐合并] 回填 itemId 失败:套餐 {} 的检查组明细为空", packageId);
            return;
        }
        Map<String, Deque<Long>> idsByKey = new HashMap<>(details.size() * 2);
        for (PackageItemDetailVo detail : details) {
            if (detail == null || detail.getItemId() == null) {
                continue;
            }
            idsByKey.computeIfAbsent(key(detail.getGroupName(), detail.getItemName()),
                    k -> new ArrayDeque<>()).add(detail.getItemId());
        }
        for (PackageItemVo item : baseItems) {
            if (item == null || item.getItemId() != null) {
                continue;
            }
            Deque<Long> ids = idsByKey.get(key(item.getGroupName(), item.getItemName()));
            if (ids != null && !ids.isEmpty()) {
                item.setItemId(ids.poll());
            }
        }
    }

    /** 把加项补进结果:组名相同 → 该组末尾;没有该组 → 尾部 */
    private void appendExtras(List<PackageItemVo> merged, List<Long> extraIds) {
        // 加项不过滤 status:例外是套餐级的显式决定,项字典里停用不该让它静默消失;
        // 要它消失就删掉例外(设计文档 §9 已知限制 5)
        List<PackageItemDetailVo> extras = packageMapper.selectItemDetailsByIds(extraIds);
        if (extras == null || extras.isEmpty()) {
            // 加项被物理删除 / 从未存在:忽略(保存侧已校验,这里只保证 C 端不 500)
            log.warn("[套餐合并] {} 个加项查不到检查项明细,已忽略: {}", extraIds.size(), extraIds);
            return;
        }
        List<PackageItemDetailVo> sorted = new ArrayList<>(extras);
        // 同一组有多个加项时按字典顺序排,保证输出稳定(不依赖 SQL 的 IN 顺序)。
        // 用显式比较器而不是 Comparator.comparing 链:后者的泛型推断在链式调用里很容易踩坑,
        // 这里比较的是三个可能为 null 的 Integer/Long,写清楚比省几行重要。
        sorted.sort((a, b) -> {
            int cmp = Integer.compare(sortKey(a.getGroupSort()), sortKey(b.getGroupSort()));
            if (cmp != 0) {
                return cmp;
            }
            cmp = Integer.compare(sortKey(a.getItemSort()), sortKey(b.getItemSort()));
            if (cmp != 0) {
                return cmp;
            }
            return Long.compare(idKey(a.getItemId()), idKey(b.getItemId()));
        });

        for (PackageItemDetailVo extra : sorted) {
            if (extra == null || extra.getItemId() == null) {
                continue;
            }
            PackageItemVo vo = new PackageItemVo();
            vo.setItemId(extra.getItemId());
            vo.setGroupName(extra.getGroupName());
            vo.setItemName(extra.getItemName());
            vo.setUnit(extra.getUnit());
            vo.setRefRange(extra.getRefRange());
            vo.setExtra(Boolean.TRUE);

            String groupName = extra.getGroupName();
            int insertAt = -1;
            if (groupName != null && !groupName.isEmpty()) {
                // 从后往前找该组的最后一项:组在结果里是连续的一段,插在段尾就是把加项挂在组末
                for (int i = merged.size() - 1; i >= 0; i--) {
                    PackageItemVo exists = merged.get(i);
                    if (exists != null && groupName.equals(exists.getGroupName())) {
                        insertAt = i + 1;
                        break;
                    }
                }
            }
            if (insertAt < 0) {
                merged.add(vo);     // 组不在本套餐:加项单独追加到尾部(详情页会多出一个组标题)
            } else {
                merged.add(insertAt, vo);
            }
        }
    }

    /** 配对键:组名 + 不可见分隔符 + 项名,避免 "A"+"BC" 与 "AB"+"C" 撞在一起 */
    private static String key(String groupName, String itemName) {
        return (groupName == null ? "" : groupName) + '\u0001' + (itemName == null ? "" : itemName);
    }

    /** sort 为 null 时排最后(数据异常不该让整批加项乱序) */
    private static int sortKey(Integer value) {
        return value == null ? Integer.MAX_VALUE : value;
    }

    private static long idKey(Long value) {
        return value == null ? Long.MAX_VALUE : value;
    }
}
