package com.kangjian.cloud.admin.handler;

import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.product.category.mapper.CategoryMapper;
import com.kangjian.cloud.product.pkg.cache.PackageCacheService;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.entity.PackageItemStateEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageItemStateMapper;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.pkg.vo.PackageItemDetailVo;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * 套餐保存时的项级例外:三条校验 + 全量替换 + "没传就不动"。
 *
 * <p>只测编排与校验落点。SQL 是否合法在 MySQL 上单独验,这里 Mapper 全 mock。
 * 与 {@code AdminPackageHandlerTest}(检查组结构)分开:那份测的是 saveGroups,
 * 这份测的是 saveItemStates,互不干扰。
 */
@ExtendWith(MockitoExtension.class)
class AdminPackageItemStatesTest {

    private static final Long PKG = 9L;

    @Mock
    private PackageMapper packageMapper;
    @Mock
    private CategoryMapper categoryMapper;
    @Mock
    private PackageCacheService packageCacheService;
    @Mock
    private PackageItemStateMapper packageItemStateMapper;

    @InjectMocks
    private AdminPackageHandler handler;

    private PackageEntity pkg() {
        PackageEntity e = new PackageEntity();
        e.setId(PKG);
        return e;
    }

    private static Map<String, Object> stateRow(Object itemId, Object state) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("itemId", itemId);
        row.put("state", state);
        return row;
    }

    /** 只有 itemStates、没有 groups 的 dto(前端只改例外时的形态) */
    private static Map<String, Object> body(List<Map<String, Object>> states) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("itemStates", states);
        return dto;
    }

    private static PackageItemDetailVo detail(Long itemId, Long groupId, String groupName, String itemName) {
        PackageItemDetailVo vo = new PackageItemDetailVo();
        vo.setItemId(itemId);
        vo.setGroupId(groupId);
        vo.setGroupName(groupName);
        vo.setItemName(itemName);
        return vo;
    }

    /* ==================== 校验三条 ==================== */

    @Test
    @DisplayName("规则 1:state 不是 0/1 → 直接拒绝,一条 SQL 都不打")
    void rejectIllegalState() {
        assertThatThrownBy(() -> handler.afterUpdate(pkg(), body(List.of(stateRow(12, 2)))))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("项级例外状态只能是 0(排除) 或 1(加项)");

        verifyNoInteractions(packageItemStateMapper);
    }

    @Test
    @DisplayName("规则 2:itemId 在 pms_item 里不存在 → 拒绝")
    void rejectUnknownItem() {
        // selectItemDetailsByIds 默认返回空列表 = 这些项都不存在
        assertThatThrownBy(() -> handler.afterUpdate(pkg(), body(List.of(stateRow(999, 0)))))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("检查项不存在: 999");

        verify(packageItemStateMapper, never()).insert(any(PackageItemStateEntity.class));
    }

    @Test
    @DisplayName("规则 3:排除的项,其所属组不在本套餐 → 拒绝并提示先引用组")
    void rejectExcludeOutsidePackage() {
        given(packageMapper.selectItemDetailsByIds(any()))
                .willReturn(List.of(detail(12L, 100L, "一般检查", "血压")));
        // 本套餐只引用了别的组
        given(packageMapper.selectPackageGroupIds(PKG)).willReturn(List.of(200L));

        assertThatThrownBy(() -> handler.afterUpdate(pkg(), body(List.of(stateRow(12, 0)))))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("所属的检查组不在本套餐内，请先引用该检查组");

        verify(packageItemStateMapper, never()).insert(any(PackageItemStateEntity.class));
    }

    @Test
    @DisplayName("规则 3:加项的组已在本套餐(既跟随又加项)→ 拒绝")
    void rejectIncludeInsidePackage() {
        given(packageMapper.selectItemDetailsByIds(any()))
                .willReturn(List.of(detail(13L, 100L, "一般检查", "胸片")));
        given(packageMapper.selectPackageGroupIds(PKG)).willReturn(List.of(100L));

        assertThatThrownBy(() -> handler.afterUpdate(pkg(), body(List.of(stateRow(13, 1)))))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("不能重复登记为加项");

        verify(packageItemStateMapper, never()).insert(any(PackageItemStateEntity.class));
    }

    @Test
    @DisplayName("超过 200 条 → 护栏报错,提示单独建检查组")
    void rejectTooManyStates() {
        List<Map<String, Object>> states = new ArrayList<>();
        for (int i = 1; i <= 201; i++) {
            states.add(stateRow(i, 0));
        }

        assertThatThrownBy(() -> handler.afterUpdate(pkg(), body(states)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("项级例外过多");

        verifyNoInteractions(packageItemStateMapper);
    }

    /* ==================== 落库 ==================== */

    @Test
    @DisplayName("校验通过:先删该套餐全部例外,再逐条插入(全量替换)")
    void replaceAllStates() {
        given(packageMapper.selectItemDetailsByIds(any())).willReturn(List.of(
                detail(12L, 100L, "一般检查", "血压"),    // 组在套餐里 → 可排除
                detail(13L, 300L, "影像检查", "胸片")));  // 组不在套餐里 → 可加项
        given(packageMapper.selectPackageGroupIds(PKG)).willReturn(List.of(100L));

        handler.afterUpdate(pkg(), body(List.of(stateRow(12, 0), stateRow(13, 1))));

        verify(packageItemStateMapper).delete(any());
        verify(packageItemStateMapper, times(2)).insert(any(PackageItemStateEntity.class));
        // 改例外也要失效详情缓存(合并后的列表变了)
        verify(packageCacheService).evictDetailAfterCommit(PKG);
    }

    @Test
    @DisplayName("dto 里没有 itemStates(前端没做) → 完全不碰例外表,现有保存流程不变")
    void keepStatesWhenFieldMissing() {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("name", "只改名字");

        handler.afterUpdate(pkg(), dto);

        verifyNoInteractions(packageItemStateMapper);
        verify(packageCacheService).evictDetailAfterCommit(PKG);
    }

    @Test
    @DisplayName("itemStates 传空数组 = 清空例外,恢复完全跟随检查组")
    void emptyArrayClearsStates() {
        handler.afterUpdate(pkg(), body(List.of()));

        verify(packageItemStateMapper).delete(any());
        verify(packageItemStateMapper, never()).insert(any(PackageItemStateEntity.class));
    }
}
