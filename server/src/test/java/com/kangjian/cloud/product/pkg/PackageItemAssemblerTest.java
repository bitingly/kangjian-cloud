package com.kangjian.cloud.product.pkg;

import com.kangjian.cloud.product.pkg.entity.PackageItemStateEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageItemStateMapper;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.pkg.service.PackageItemAssembler;
import com.kangjian.cloud.product.pkg.vo.PackageItemDetailVo;
import com.kangjian.cloud.product.pkg.vo.PackageItemVo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 套餐项级例外的合并逻辑:基准项(引用检查组)+ 例外(排除 / 加项)→ 套餐实际包含的项。
 *
 * <p>只测纯逻辑:该剔除谁、该补谁、补到哪个位置、脏数据是否吞掉。
 * SQL 是否合法在 MySQL 上单独验,这里不造数据库(Mapper 全用 mock)。
 */
class PackageItemAssemblerTest {

    private static final Long PKG = 7L;

    private PackageItemStateMapper stateMapper;
    private PackageMapper packageMapper;
    private PackageItemAssembler assembler;

    @BeforeEach
    void setUp() {
        stateMapper = mock(PackageItemStateMapper.class);
        packageMapper = mock(PackageMapper.class);
        assembler = new PackageItemAssembler(stateMapper, packageMapper);
    }

    /* ==================== 造数据 ==================== */

    /** 基准项:C 端 selectItemsByPackageId 返回的形态(可以带 id,也可以不带 id) */
    private static PackageItemVo base(Long itemId, String groupName, String itemName) {
        PackageItemVo vo = new PackageItemVo();
        vo.setItemId(itemId);
        vo.setGroupName(groupName);
        vo.setItemName(itemName);
        vo.setUnit("U/L");
        vo.setRefRange("7-40");
        return vo;
    }

    private static PackageItemStateEntity state(Long itemId, int state) {
        PackageItemStateEntity e = new PackageItemStateEntity();
        e.setPackageId(PKG);
        e.setItemId(itemId);
        e.setState(state);
        return e;
    }

    /** 项字典 / 明细查询的返回形态(带组名与排序键) */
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

    private static List<Long> idsOf(List<PackageItemVo> items) {
        return items.stream().map(PackageItemVo::getItemId).toList();
    }

    private static List<String> namesOf(List<PackageItemVo> items) {
        return items.stream().map(PackageItemVo::getItemName).toList();
    }

    /* ==================== 用例 ==================== */

    @Test
    @DisplayName("无例外:原样返回同一个列表,一次项查询都不打")
    void noExceptionReturnsBase() {
        when(stateMapper.selectList(any())).thenReturn(List.of());
        List<PackageItemVo> base = List.of(
                base(11L, "一般检查", "身高"),
                base(12L, "一般检查", "血压"),
                base(13L, "血液检查", "血红蛋白"));

        List<PackageItemVo> merged = assembler.assemble(PKG, base);

        // isSameAs:零开销路径必须是"同一个 List",不能顺手 new 一个再拷贝
        assertThat(merged).isSameAs(base);
        // 没有例外就不该去查明细(给基准项回填 id 的那次查询也不该发生)
        verifyNoInteractions(packageMapper);
    }

    @Test
    @DisplayName("排除 1 项:少 1 项,其余顺序不变")
    void excludeOneItem() {
        when(stateMapper.selectList(any())).thenReturn(List.of(state(12L, PackageItemStateEntity.STATE_EXCLUDE)));
        List<PackageItemVo> base = List.of(
                base(11L, "一般检查", "身高"),
                base(12L, "一般检查", "血压"),
                base(13L, "血液检查", "血红蛋白"));

        List<PackageItemVo> merged = assembler.assemble(PKG, base);

        assertThat(idsOf(merged)).containsExactly(11L, 13L);
        assertThat(namesOf(merged)).containsExactly("身高", "血红蛋白");
        // 剩下的项不该被打上"加项"标记
        assertThat(merged).allSatisfy(item -> assertThat(item.getExtra()).isNull());
    }

    @Test
    @DisplayName("加项 1 个(该组不在本套餐里):追加到尾部且 extra=true")
    void addOneExtraItem() {
        when(stateMapper.selectList(any())).thenReturn(List.of(state(99L, PackageItemStateEntity.STATE_INCLUDE)));
        when(packageMapper.selectItemDetailsByIds(any()))
                .thenReturn(List.of(detail(99L, 800L, "影像检查", "胸片", 3, 1)));
        List<PackageItemVo> base = List.of(
                base(11L, "一般检查", "身高"),
                base(12L, "一般检查", "血压"));

        List<PackageItemVo> merged = assembler.assemble(PKG, base);

        assertThat(idsOf(merged)).containsExactly(11L, 12L, 99L);
        PackageItemVo extra = merged.get(2);
        assertThat(extra.getItemName()).isEqualTo("胸片");
        // 组名不同 → 追加到尾部(详情页会多出一个"影像检查"分组)
        assertThat(extra.getGroupName()).isEqualTo("影像检查");
        assertThat(extra.getUnit()).isEqualTo("U/L");
        assertThat(extra.getRefRange()).isEqualTo("7-40");
        assertThat(extra.getExtra()).isTrue();
    }

    @Test
    @DisplayName("加项落在已存在的组:插在该组末尾,不是列表末尾")
    void addExtraIntoExistingGroup() {
        when(stateMapper.selectList(any())).thenReturn(List.of(state(99L, PackageItemStateEntity.STATE_INCLUDE)));
        when(packageMapper.selectItemDetailsByIds(any()))
                .thenReturn(List.of(detail(99L, 200L, "一般检查", "色觉", 1, 9)));
        List<PackageItemVo> base = List.of(
                base(11L, "一般检查", "身高"),
                base(12L, "一般检查", "血压"),
                base(13L, "血液检查", "血红蛋白"));

        List<PackageItemVo> merged = assembler.assemble(PKG, base);

        assertThat(idsOf(merged)).containsExactly(11L, 12L, 99L, 13L);
        assertThat(merged.get(2).getExtra()).isTrue();
    }

    @Test
    @DisplayName("同时排除 + 加项:数量正确、itemId 正确")
    void excludeAndAddTogether() {
        when(stateMapper.selectList(any())).thenReturn(List.of(
                state(12L, PackageItemStateEntity.STATE_EXCLUDE),
                state(99L, PackageItemStateEntity.STATE_INCLUDE)));
        when(packageMapper.selectItemDetailsByIds(any()))
                .thenReturn(List.of(detail(99L, 800L, "影像检查", "胸片", 3, 1)));
        List<PackageItemVo> base = List.of(
                base(11L, "一般检查", "身高"),
                base(12L, "一般检查", "血压"),
                base(13L, "血液检查", "血红蛋白"));

        List<PackageItemVo> merged = assembler.assemble(PKG, base);

        // 3 - 1 + 1 = 3
        assertThat(merged).hasSize(3);
        assertThat(idsOf(merged)).containsExactly(11L, 13L, 99L);
    }

    @Test
    @DisplayName("例外里给了不存在的 itemId:忽略,不抛异常(C 端不能 500)")
    void unknownItemIdIsIgnored() {
        when(stateMapper.selectList(any())).thenReturn(List.of(
                state(999L, PackageItemStateEntity.STATE_EXCLUDE),
                state(888L, PackageItemStateEntity.STATE_INCLUDE)));
        // 加项查不到明细(被物理删除 / 从未存在)
        when(packageMapper.selectItemDetailsByIds(any())).thenReturn(List.of());
        List<PackageItemVo> base = List.of(
                base(11L, "一般检查", "身高"),
                base(12L, "一般检查", "血压"));

        List<PackageItemVo> merged = assembler.assemble(PKG, base);

        // 排除项匹配不上 → 不误删;加项查不到 → 不补;结果与基准一致
        assertThat(idsOf(merged)).containsExactly(11L, 12L);
    }

    @Test
    @DisplayName("基准项没有 itemId(线上真实形态):先回填 id 再按 id 排除")
    void backfillItemIdsThenExclude() {
        when(stateMapper.selectList(any())).thenReturn(List.of(state(12L, PackageItemStateEntity.STATE_EXCLUDE)));
        // 基准查询不带 id,组装时用"同一过滤条件"的明细查询回填
        when(packageMapper.selectItemDetailsByPackageId(anyLong())).thenReturn(Arrays.asList(
                detail(11L, 100L, "一般检查", "身高", 1, 1),
                detail(12L, 100L, "一般检查", "血压", 1, 2),
                detail(13L, 200L, "血液检查", "血红蛋白", 2, 1)));
        List<PackageItemVo> base = new ArrayList<>(List.of(
                base(null, "一般检查", "身高"),
                base(null, "一般检查", "血压"),
                base(null, "血液检查", "血红蛋白")));

        List<PackageItemVo> merged = assembler.assemble(PKG, base);

        assertThat(namesOf(merged)).containsExactly("身高", "血红蛋白");
        // 回填之后剩下的项也带上了 id,前端 / 下一次保存能直接复用
        assertThat(idsOf(merged)).containsExactly(11L, 13L);
    }
}
