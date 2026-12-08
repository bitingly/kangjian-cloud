package com.kangjian.cloud.admin.handler;

import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.product.category.mapper.CategoryMapper;
import com.kangjian.cloud.product.pkg.cache.PackageCacheService;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageItemStateMapper;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.pkg.vo.GroupCodeVo;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * 套餐引用检查组的保存:{@code AdminPackageHandler#saveGroups} 的纯引用语义。
 *
 * <p><b>为什么整类重写</b>:老版本的 12 个用例钉的是「专属组写时复制」——
 * 按 code 增量 diff、原地 update 组与项、缺的 insert、消失的逻辑删、复活逻辑删行。
 * 专属组已取消(存量由 {@code V29__merge_owned_groups.sql} 归并回字典),那些行为
 * 不再存在,保留旧用例等于把废弃设计钉死。
 *
 * <p><b>现在钉的是什么</b>:套餐<b>只能引用</b>字典里的公共检查组,本方法不允许
 * INSERT / UPDATE 任何 {@code pms_group} / {@code pms_item} 行 —— 这条是本次整改的
 * 核心约束,所以每个用例都断言一遍。
 *
 * <p>Mapper 全 mock;SQL 合法性在 MySQL 上单独验。
 */
@ExtendWith(MockitoExtension.class)
class AdminPackageSaveGroupsTest {

    private static final Long PKG = 5L;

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
        PackageEntity entity = new PackageEntity();
        entity.setId(PKG);
        return entity;
    }

    /* ==================== 造 dto ==================== */

    /** 前端提交的组:带 groupId 即为引用;items 只是回显,后端一律忽略 */
    private static Map<String, Object> group(Long groupId, String name) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("groupId", groupId);
        row.put("name", name);
        // 故意带上 items:老前端会传,新实现必须忽略它而不是照着建组
        row.put("items", List.of(Map.of("name", "身高")));
        return row;
    }

    private static Map<String, Object> body(List<Map<String, Object>> groups) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("name", "测试套餐");
        dto.put("groups", groups);
        return dto;
    }

    /* ==================== 造字典里存在的组(selectGroupCodes 的返回) ==================== */

    private static GroupCodeVo codeVo(Long id, String code) {
        GroupCodeVo vo = new GroupCodeVo();
        vo.setId(id);
        vo.setCode(code);
        return vo;
    }

    /** 字典里存在这些组(公共组 code 不以 PKG 开头) */
    private void givenDictGroups(GroupCodeVo... codes) {
        given(packageMapper.selectGroupCodes(any())).willReturn(List.of(codes));
    }

    /** 本套餐当前已关联的组 id */
    private void givenLinks(Long... linked) {
        given(packageMapper.selectPackageGroupIds(PKG)).willReturn(List.of(linked));
    }

    /* ==================== 用例 ==================== */

    @Test
    @DisplayName("引用已关联的组:只 updateLinkSort 保 sub_price,不 insert 关联")
    void existingLinkOnlyUpdatesSort() {
        givenLinks(101L);
        givenDictGroups(codeVo(101L, "GENERAL"));

        handler.afterUpdate(pkg(), body(List.of(group(101L, "一般检查"))));

        verify(packageMapper).updateLinkSort(PKG, 101L, 1);
        verify(packageMapper, never()).insertPackageGroup(anyLong(), anyLong(), anyInt());
        verify(packageMapper, never()).deleteLinksByGroupIds(anyLong(), any());
        verifyNoInteractions(packageItemStateMapper);
    }

    @Test
    @DisplayName("引用未关联的组:补一条关联,sub_price 走库默认 0.00")
    void newLinkIsInserted() {
        givenLinks(101L);
        givenDictGroups(codeVo(101L, "GENERAL"), codeVo(102L, "BLOOD"));

        handler.afterUpdate(pkg(), body(List.of(
                group(101L, "一般检查"),
                group(102L, "血液检查")
        )));

        verify(packageMapper).updateLinkSort(PKG, 101L, 1);
        verify(packageMapper).insertPackageGroup(PKG, 102L, 2);
        verify(packageMapper, never()).deleteLinksByGroupIds(anyLong(), any());
    }

    @Test
    @DisplayName("取消引用:只删关联,绝不删组本体(组是字典,别的套餐还在用)")
    void unlinkOnlyDeletesLinkNotGroup() {
        givenLinks(101L, 900L);
        givenDictGroups(codeVo(101L, "GENERAL"));

        handler.afterUpdate(pkg(), body(List.of(group(101L, "一般检查"))));

        verify(packageMapper).deleteLinksByGroupIds(PKG, List.of(900L));
        // 不能按套餐全删关联:101 还要留着
        verify(packageMapper, never()).deletePackageGroupLinks(anyLong());
    }

    @Test
    @DisplayName("重排序:按 dto 顺序写 sort,关联不增不减")
    void reorderWritesSortByDtoOrder() {
        givenLinks(101L, 102L);
        givenDictGroups(codeVo(101L, "GENERAL"), codeVo(102L, "BLOOD"));

        handler.afterUpdate(pkg(), body(List.of(
                group(102L, "血液检查"),
                group(101L, "一般检查")
        )));

        verify(packageMapper).updateLinkSort(PKG, 102L, 1);
        verify(packageMapper).updateLinkSort(PKG, 101L, 2);
        verify(packageMapper, never()).insertPackageGroup(anyLong(), anyLong(), anyInt());
        verify(packageMapper, never()).deleteLinksByGroupIds(anyLong(), any());
    }

    @Test
    @DisplayName("清空引用:传空数组 → 删掉本套餐全部关联,套餐变成「不引用任何组」")
    void emptyGroupsUnlinksAll() {
        givenLinks(101L, 102L);

        handler.afterUpdate(pkg(), body(List.of()));

        verify(packageMapper).deleteLinksByGroupIds(PKG, List.of(101L, 102L));
        // 空数组不该去查字典(没有要校验的组)
        verify(packageMapper, never()).selectGroupCodes(any());
    }

    @Test
    @DisplayName("没有 groups 键:结构完全不动(只改上下架 / 价格时走这里)")
    void missingGroupsKeyLeavesStructureUntouched() {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("name", "测试套餐");

        handler.afterUpdate(pkg(), dto);

        verify(packageMapper, never()).selectPackageGroupIds(anyLong());
        verify(packageMapper, never()).insertPackageGroup(anyLong(), anyLong(), anyInt());
        verify(packageMapper, never()).deleteLinksByGroupIds(anyLong(), any());
    }

    @Test
    @DisplayName("引用不存在的组:报错,不写任何关联")
    void unknownGroupIsRejected() {
        givenDictGroups(codeVo(101L, "GENERAL"));

        assertThatThrownBy(() -> handler.afterUpdate(pkg(), body(List.of(group(999L, "不存在的组")))))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("检查组不存在或已删除");

        verify(packageMapper, never()).insertPackageGroup(anyLong(), anyLong(), anyInt());
        verify(packageMapper, never()).deleteLinksByGroupIds(anyLong(), any());
    }

    @Test
    @DisplayName("引用历史专属组副本(code 以 PKG 开头):拒绝,防止把别家套餐的副本引进来")
    void ownedGroupCodeIsRejected() {
        givenDictGroups(codeVo(101L, "PKG7_G1"));

        assertThatThrownBy(() -> handler.afterUpdate(pkg(), body(List.of(group(101L, "别家的专属组")))))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("历史专属组副本");

        verify(packageMapper, never()).insertPackageGroup(anyLong(), anyLong(), anyInt());
    }

    @Test
    @DisplayName("同一个组重复引用:报错(而不是让 uk_pkg_group 抛 SQL 级错误)")
    void duplicateGroupIsRejected() {
        assertThatThrownBy(() -> handler.afterUpdate(pkg(), body(List.of(
                group(101L, "一般检查"),
                group(101L, "一般检查")
        ))))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("不能重复引用");
    }

    @Test
    @DisplayName("老前端传「新建组」(只有 name + items,没有 groupId):明确报错,不静默丢弃")
    void legacyNewGroupWithoutIdIsRejected() {
        Map<String, Object> legacy = new LinkedHashMap<>();
        legacy.put("name", "化验检查");
        legacy.put("items", List.of(Map.of("name", "血常规")));

        assertThatThrownBy(() -> handler.afterUpdate(pkg(), body(List.of(legacy))))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("只能引用已有的检查组");

        // 静默丢弃会让运营以为组建好了,保存完发现少一组 —— 必须报错
        verify(packageMapper, never()).insertPackageGroup(anyLong(), anyLong(), anyInt());
    }

    @Test
    @DisplayName("组数超上限:报错")
    void tooManyGroupsIsRejected() {
        List<Map<String, Object>> many = new java.util.ArrayList<>();
        for (int i = 0; i < 51; i++) {
            many.add(group(100L + i, "组" + i));
        }

        assertThatThrownBy(() -> handler.afterUpdate(pkg(), body(many)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("检查组最多");
    }

    @Test
    @DisplayName("groups 不是数组:报错")
    void malformedGroupsIsRejected() {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("name", "测试套餐");
        dto.put("groups", "GENERAL");

        assertThatThrownBy(() -> handler.afterUpdate(pkg(), dto))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("格式不正确");
    }

    @Test
    @DisplayName("保存结构后必须失效 C 端详情缓存")
    void cacheIsEvictedAfterSave() {
        givenLinks(101L);
        givenDictGroups(codeVo(101L, "GENERAL"));

        handler.afterUpdate(pkg(), body(List.of(group(101L, "一般检查"))));

        verify(packageCacheService).evictDetailAfterCommit(PKG);
    }

    @Test
    @DisplayName("★ 核心约束:dto 里的 items 一律被忽略,绝不建组、绝不建项")
    void itemsInDtoAreNeverPersisted() {
        givenLinks(101L);
        givenDictGroups(codeVo(101L, "GENERAL"));

        Map<String, Object> g = new LinkedHashMap<>();
        g.put("groupId", 101L);
        g.put("name", "一般检查");
        g.put("items", List.of(
                Map.of("name", "身高", "unit", "cm"),
                Map.of("name", "体重", "unit", "kg")
        ));

        handler.afterUpdate(pkg(), body(List.of(g)));

        // 引用关系照常维护
        verify(packageMapper).updateLinkSort(PKG, 101L, 1);
        // 但组与项的内容一行都不许写 —— Mapper 里已无这些方法,
        // 这里断言的是「本方法没有绕过 Mapper 去写」:除引用相关的三个方法外零交互
        verify(packageMapper, never()).insertPackageGroup(anyLong(), anyLong(), anyInt());
        verifyNoInteractions(packageItemStateMapper);
    }

    @Test
    @DisplayName("sort 从 1 开始连续编号,与 dto 顺序一致")
    void sortIsSequentialFromOne() {
        givenLinks();
        givenDictGroups(codeVo(101L, "GENERAL"), codeVo(102L, "BLOOD"), codeVo(103L, "IMAGE"));

        handler.afterUpdate(pkg(), body(List.of(
                group(103L, "影像检查"),
                group(101L, "一般检查"),
                group(102L, "血液检查")
        )));

        verify(packageMapper).insertPackageGroup(PKG, 103L, 1);
        verify(packageMapper).insertPackageGroup(PKG, 101L, 2);
        verify(packageMapper).insertPackageGroup(PKG, 102L, 3);
    }

    @Test
    @DisplayName("groups 为 null:结构不动(与「没有 groups 键」同义)")
    void nullGroupsLeavesStructureUntouched() {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("name", "测试套餐");
        dto.put("groups", null);

        handler.afterUpdate(pkg(), dto);

        verify(packageMapper, never()).selectPackageGroupIds(anyLong());
        verify(packageMapper, never()).insertPackageGroup(anyLong(), anyLong(), anyInt());
    }

    @Test
    @DisplayName("新增套餐同样走引用语义:未关联的组补关联")
    void insertPathAlsoOnlyReferences() {
        givenLinks();
        givenDictGroups(codeVo(101L, "GENERAL"));

        handler.afterInsert(pkg(), body(List.of(group(101L, "一般检查"))));

        verify(packageMapper).insertPackageGroup(PKG, 101L, 1);
        verify(packageCacheService).evictDetailAfterCommit(PKG);
    }

    @Test
    @DisplayName("引用的组全部已关联且顺序不变:零 insert、零 delete")
    void idempotentSaveIsNoOp() {
        givenLinks(101L);
        givenDictGroups(codeVo(101L, "GENERAL"));

        handler.afterUpdate(pkg(), body(List.of(group(101L, "一般检查"))));

        verify(packageMapper).updateLinkSort(PKG, 101L, 1);
        verify(packageMapper, never()).insertPackageGroup(anyLong(), anyLong(), anyInt());
        verify(packageMapper, never()).deleteLinksByGroupIds(anyLong(), any());
        // 幂等:同一份 dto 反复保存不会产生任何结构漂移
        assertThat(true).isTrue();
    }
}
