package com.kangjian.cloud.product.pkg;

import com.kangjian.cloud.product.pkg.entity.PackageItemStateEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageItemStateMapper;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.pkg.service.PackageCountResolver;
import com.kangjian.cloud.product.pkg.service.PackageItemAssembler;
import com.kangjian.cloud.product.pkg.vo.PackageCountVo;
import com.kangjian.cloud.product.pkg.vo.PackageItemDetailVo;
import com.kangjian.cloud.product.pkg.vo.PackageItemVo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 「列表卡片 X 组 / Y 项」的唯一计数入口:聚合基线 + 项级例外的合并口径。
 *
 * <p>三类要锁死的行为:
 * <ol>
 *   <li><b>零开销</b>:空入参一个 mapper 都不打;没有例外的套餐只用聚合 SQL,
 *       不查明细、不进 assembler(存量套餐的列表查询次数与改造前完全一致);</li>
 *   <li><b>同口径</b>:有例外的套餐必须用 assembler 合并后的列表算,并且分组键与
 *       {@code PackageCacheService#loadDetailFromDb} 逐字一致 —— 组名为 null / 空白时
 *       兜底成"其他",两个这样的项只算 1 组(详情页也是这么分组的);</li>
 *   <li><b>不漏套餐</b>:聚合 SQL 没返回的套餐(没挂组 / 组全失效)只要有例外,
 *       也要在结果里补一条,不能因为 base 缺失就消失。</li>
 * </ol>
 *
 * <p>Mapper 全 mock,不造数据库:SQL 是否合法在 MySQL 上单独验,这里只验"用哪个数、怎么算"。
 * 每个用例都用真实 {@code PackageItemAssembler} 或它的 mock,两种都覆盖:
 * 前两个用例要断言"assembler 没被调用",所以必须是 mock;其余用例走真合并,
 * 顺带证明 resolver 拿到的确实是合并后的列表。
 */
class PackageCountResolverTest {

    private static final Long PKG_A = 1L;
    private static final Long PKG_B = 2L;
    private static final Long PKG_C = 3L;

    private PackageMapper packageMapper;
    private PackageItemStateMapper stateMapper;
    /** 用来断言"无例外时一次都不进 assembler" */
    private PackageItemAssembler assemblerMock;
    /** 只带 mock assembler,用于空入参 / 无例外 / 补 base 缺失 三个用例 */
    private PackageCountResolver resolver;
    /** 真 assembler:验证"计数确实来自合并结果",而不是把基准项当结果 */
    private PackageCountResolver realResolver;

    @BeforeEach
    void setUp() {
        packageMapper = mock(PackageMapper.class);
        stateMapper = mock(PackageItemStateMapper.class);
        assemblerMock = mock(PackageItemAssembler.class);
        resolver = new PackageCountResolver(packageMapper, stateMapper, assemblerMock);
        realResolver = new PackageCountResolver(packageMapper, stateMapper,
                new PackageItemAssembler(stateMapper, packageMapper));
    }

    /* ==================== 造数据 ==================== */

    /** 聚合 SQL 的一行 */
    private static PackageCountVo countRow(Long packageId, int groups, int items) {
        PackageCountVo vo = new PackageCountVo();
        vo.setPackageId(packageId);
        vo.setGroupCount(groups);
        vo.setItemCount(items);
        return vo;
    }

    /** 基准项(selectItemsByPackageId 的返回形态:线上不带 itemId) */
    private static PackageItemVo base(String groupName, String itemName) {
        PackageItemVo vo = new PackageItemVo();
        vo.setGroupName(groupName);
        vo.setItemName(itemName);
        vo.setUnit("U/L");
        vo.setRefRange("7-40");
        return vo;
    }

    /** 合并后的项(带 itemId,带组的项) */
    private static PackageItemVo item(Long itemId, String groupName, String itemName) {
        PackageItemVo vo = base(groupName, itemName);
        vo.setItemId(itemId);
        return vo;
    }

    /** 项明细(assembler 回填 id / 取加项元数据用) */
    private static PackageItemDetailVo detail(Long itemId, Long groupId, String groupName,
                                              String itemName, int groupSort, int itemSort) {
        PackageItemDetailVo vo = new PackageItemDetailVo();
        vo.setItemId(itemId);
        vo.setGroupId(groupId);
        vo.setGroupName(groupName);
        vo.setItemName(itemName);
        vo.setUnit("U/L");
        vo.setRefRange("7-40");
        vo.setGroupSort(groupSort);
        vo.setItemSort(itemSort);
        return vo;
    }

    private static PackageItemStateEntity state(Long itemId, int state) {
        PackageItemStateEntity e = new PackageItemStateEntity();
        e.setPackageId(PKG_A);
        e.setItemId(itemId);
        e.setState(state);
        return e;
    }

    /** 6 项 / 2 组:一般检查 3 项(11~13)、血液检查 3 项(14~16) */
    private static List<PackageItemDetailVo> sixItemDetails() {
        return List.of(
                detail(11L, 100L, "一般检查", "身高", 1, 1),
                detail(12L, 100L, "一般检查", "血压", 1, 2),
                detail(13L, 100L, "一般检查", "体重", 1, 3),
                detail(14L, 200L, "血液检查", "血红蛋白", 2, 1),
                detail(15L, 200L, "血液检查", "白细胞", 2, 2),
                detail(16L, 200L, "血液检查", "血小板", 2, 3));
    }

    private static List<PackageItemVo> sixItemBase() {
        List<PackageItemVo> list = new ArrayList<>();
        for (PackageItemDetailVo d : sixItemDetails()) {
            list.add(base(d.getGroupName(), d.getItemName()));
        }
        return list;
    }

    /* ==================== 用例 ==================== */

    @Test
    @DisplayName("空入参:返回空 Map,并且一个 mapper / assembler 都不调用")
    void emptyInputReturnsEmptyMap() {
        assertThat(resolver.resolve(null)).isEmpty();
        assertThat(resolver.resolve(List.of())).isEmpty();
        assertThat(resolver.resolve(Collections.emptySet())).isEmpty();
        // 全是 null 的集合同样按空处理:不能让 SQL 拼出 IN (null)
        assertThat(resolver.resolve(Arrays.asList((Long) null))).isEmpty();

        verifyNoInteractions(packageMapper, stateMapper, assemblerMock);
    }

    @Test
    @DisplayName("无例外的套餐:直接用聚合 SQL 的计数,不查明细、不进 assembler")
    void noStatesUsesAggregatedCounts() {
        when(packageMapper.selectCountsByPackageIds(any()))
                .thenReturn(List.of(countRow(PKG_A, 3, 18)));
        when(stateMapper.selectPackageIdsWithStates(any())).thenReturn(List.of());

        Map<Long, PackageCountVo> counts = resolver.resolve(List.of(PKG_A));

        assertThat(counts).hasSize(1);
        assertThat(counts.get(PKG_A).getGroupCount()).isEqualTo(3);
        assertThat(counts.get(PKG_A).getItemCount()).isEqualTo(18);
        // 热路径不变:没例外就不该回源明细,也不该进 assembler
        verify(packageMapper, never()).selectItemsByPackageId(any());
        verify(assemblerMock, never()).assemble(any(), any());
    }

    @Test
    @DisplayName("有例外的套餐:用合并后的结果算 —— base 2 组 6 项,排除 1 项后是 5 项")
    void statesUseMergedCounts() {
        when(packageMapper.selectCountsByPackageIds(any()))
                .thenReturn(List.of(countRow(PKG_A, 2, 6)));
        when(stateMapper.selectPackageIdsWithStates(any())).thenReturn(List.of(PKG_A));
        // 真 assembler:例外表返回"排除 12",基准项不带 id → 它会先回填 id
        when(stateMapper.selectList(any()))
                .thenReturn(List.of(state(12L, PackageItemStateEntity.STATE_EXCLUDE)));
        when(packageMapper.selectItemsByPackageId(PKG_A)).thenReturn(sixItemBase());
        when(packageMapper.selectItemDetailsByPackageId(PKG_A)).thenReturn(sixItemDetails());

        Map<Long, PackageCountVo> counts = realResolver.resolve(List.of(PKG_A));

        // 合并后 5 项 / 2 组;若错用 base,这里会是 6
        assertThat(counts.get(PKG_A).getItemCount()).isEqualTo(5);
        assertThat(counts.get(PKG_A).getGroupCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("加项来自套餐未引用的组:合并后组数 +1(2 组 → 3 组)")
    void extraItemFromNewGroupRaisesGroupCount() {
        // base 说 2 组 3 项;加项落在"影像检查"(本套餐没引用这一组)
        when(packageMapper.selectCountsByPackageIds(any()))
                .thenReturn(List.of(countRow(PKG_A, 2, 3)));
        when(stateMapper.selectPackageIdsWithStates(any())).thenReturn(List.of(PKG_A));
        when(stateMapper.selectList(any()))
                .thenReturn(List.of(state(99L, PackageItemStateEntity.STATE_INCLUDE)));
        when(packageMapper.selectItemsByPackageId(PKG_A)).thenReturn(List.of(
                base("一般检查", "身高"),
                base("一般检查", "血压"),
                base("血液检查", "血红蛋白")));
        when(packageMapper.selectItemDetailsByPackageId(PKG_A)).thenReturn(List.of(
                detail(11L, 100L, "一般检查", "身高", 1, 1),
                detail(12L, 100L, "一般检查", "血压", 1, 2),
                detail(13L, 200L, "血液检查", "血红蛋白", 2, 1)));
        when(packageMapper.selectItemDetailsByIds(any()))
                .thenReturn(List.of(detail(99L, 300L, "影像检查", "胸片", 3, 1)));

        Map<Long, PackageCountVo> counts = realResolver.resolve(List.of(PKG_A));

        assertThat(counts.get(PKG_A).getItemCount()).isEqualTo(4);  // 3 + 1
        assertThat(counts.get(PKG_A).getGroupCount()).isEqualTo(3);  // 2 + 1,不是 base 的 2
    }

    @Test
    @DisplayName("混合场景:3 个套餐只有 1 个有例外 → 只有它走 assembler,Map 大小仍是 3")
    void mixedPackagesOnlyOneUsesMerged() {
        when(packageMapper.selectCountsByPackageIds(any())).thenReturn(List.of(
                countRow(PKG_A, 2, 6),
                countRow(PKG_B, 1, 3),
                countRow(PKG_C, 3, 9)));
        when(stateMapper.selectPackageIdsWithStates(any())).thenReturn(List.of(PKG_A));
        when(stateMapper.selectList(any()))
                .thenReturn(List.of(state(12L, PackageItemStateEntity.STATE_EXCLUDE)));
        when(packageMapper.selectItemsByPackageId(PKG_A)).thenReturn(sixItemBase());
        when(packageMapper.selectItemDetailsByPackageId(PKG_A)).thenReturn(sixItemDetails());

        Map<Long, PackageCountVo> counts = realResolver.resolve(List.of(PKG_A, PKG_B, PKG_C));

        assertThat(counts).hasSize(3);
        assertThat(counts.get(PKG_A).getItemCount()).isEqualTo(5);   // 合并后
        assertThat(counts.get(PKG_B).getItemCount()).isEqualTo(3);   // 聚合值原样
        assertThat(counts.get(PKG_C).getItemCount()).isEqualTo(9);
        assertThat(counts.get(PKG_B).getGroupCount()).isEqualTo(1);
        assertThat(counts.get(PKG_C).getGroupCount()).isEqualTo(3);
        // 只有有例外的那个套餐回源明细
        verify(packageMapper).selectItemsByPackageId(PKG_A);
        verify(packageMapper, never()).selectItemsByPackageId(PKG_B);
        verify(packageMapper, never()).selectItemsByPackageId(PKG_C);
    }

    @Test
    @DisplayName("聚合 SQL 没返回该套餐、但它有例外:结果里要补一条,不能漏")
    void packageMissingFromBaseStillReturned() {
        // base 空行:套餐没挂组 / 组全失效,聚合 SQL 一行都没有
        when(packageMapper.selectCountsByPackageIds(any())).thenReturn(List.of());
        when(stateMapper.selectPackageIdsWithStates(any())).thenReturn(List.of(PKG_A));
        // 真 assembler:例外表为空 → 快路径,计数就是基准项本身(1 组 2 项)
        when(stateMapper.selectList(any())).thenReturn(List.of());
        when(packageMapper.selectItemsByPackageId(PKG_A)).thenReturn(List.of(
                base("一般检查", "身高"),
                base("一般检查", "血压")));

        Map<Long, PackageCountVo> counts = realResolver.resolve(List.of(PKG_A));

        assertThat(counts).hasSize(1);
        assertThat(counts.get(PKG_A)).isNotNull();
        assertThat(counts.get(PKG_A).getPackageId()).isEqualTo(PKG_A);
        assertThat(counts.get(PKG_A).getGroupCount()).isEqualTo(1);
        assertThat(counts.get(PKG_A).getItemCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("分组键与详情同口径:null / 空白组名兜底成\"其他\",合并成 1 组")
    void blankGroupNameFallsBackToOthers() {
        when(packageMapper.selectCountsByPackageIds(any()))
                .thenReturn(List.of(countRow(PKG_A, 9, 9)));
        when(stateMapper.selectPackageIdsWithStates(any())).thenReturn(List.of(PKG_A));
        when(packageMapper.selectItemsByPackageId(PKG_A)).thenReturn(List.of());
        // 合并结果里:null、全空白、"其他" 三个组名 —— 详情页 loadDetailFromDb 会把前两个
        // 都兜底成 "其他",三个键落在同一组,所以 groupCount = 1 而不是 3。
        // 如果这里改成"忽略 null"或"null 单独算一组",本用例会立刻失败。
        when(assemblerMock.assemble(any(), any())).thenReturn(List.of(
                item(11L, null, "身高"),
                item(12L, "   ", "血压"),
                item(13L, "其他", "体重")));

        Map<Long, PackageCountVo> counts = resolver.resolve(List.of(PKG_A));

        assertThat(counts.get(PKG_A).getGroupCount()).isEqualTo(1);
        assertThat(counts.get(PKG_A).getItemCount()).isEqualTo(3);

        // 反向确认:两个不同的真实组名不会被合成一组
        when(assemblerMock.assemble(any(), any())).thenReturn(List.of(
                item(11L, "一般检查", "身高"),
                item(12L, "血液检查", "血红蛋白")));
        assertThat(resolver.resolve(List.of(PKG_A)).get(PKG_A).getGroupCount()).isEqualTo(2);
    }
}
