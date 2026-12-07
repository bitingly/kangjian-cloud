package com.kangjian.cloud.admin.handler;

import com.kangjian.cloud.product.category.mapper.CategoryMapper;
import com.kangjian.cloud.product.pkg.cache.PackageCacheService;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageItemStateMapper;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.pkg.vo.OwnedStructureRow;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * 套餐结构保存:{@code AdminPackageHandler#saveGroups} 的增量 diff。
 *
 * <p>为什么要单独一个测试类:{@code AdminPackageHandlerTest} 覆盖的是"不传 groups 不动结构 /
 * 组数上限 / 缓存失效"这类外壳行为,本类只钉住新保存语义的落点 ——
 * <b>按身份匹配(groupId / itemId → code → name)、只 update 不重插、缺的插、消失的逻辑删、
 * 共享组只调顺序或取消引用(不删组)</b>。SQL 是否合法在 MySQL 上单独验,这里 Mapper 全 mock。
 *
 * <p>Mockito 两个坑,写的时候踩过:
 * <ol>
 *   <li>MyBatis-Plus 的 {@code BaseMapper} 有 {@code insert(T)} / {@code insert(Collection<T>)}
 *       两个重载,裸 {@code any()} 会编译歧义 —— 必须写 {@code any(具体类型.class)}。
 *       {@code PackageItemStateMapper} 在本类里只用于 {@code deleteByItemIds},所以直接用
 *       {@code verifyNoInteractions} / 具体方法断言,不碰 {@code insert}。</li>
 *   <li>{@code softDeleteItemsByIds} 的实参是 {@code LinkedHashSet},和目标 {@code List}
 *       不满足 {@code Set.equals(List)},不能直接 {@code verify(..., List.of(x))};
 *       用 {@link ArgumentCaptor} 取出集合再断言。</li>
 * </ol>
 */
@ExtendWith(MockitoExtension.class)
class AdminPackageSaveGroupsTest {

    private static final Long PKG = 5L;

    /**
     * 保存时拼出来的 LIKE 模式。{@code _} 是 LIKE 单字符通配符,不转义的话
     * {@code PKG5_G%} 会连 {@code PKG5xG...} 一起匹配 —— 这里顺带把转义行为钉住。
     */
    private static final String CODE_PATTERN = "PKG5!_G%";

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

    /** 前端提交的检查项:只给 name 时 unit / refRange 为空串,resultType 缺省按 1 */
    private static Map<String, Object> item(String name) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("name", name);
        return row;
    }

    /** 带 itemId 的检查项(编辑页回显后原样带回的形态) */
    private static Map<String, Object> item(Long itemId, String name) {
        Map<String, Object> row = item(name);
        row.put("itemId", itemId);
        return row;
    }

    @SafeVarargs
    private static Map<String, Object> group(String name, Map<String, Object>... items) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("name", name);
        row.put("items", List.of(items));
        return row;
    }

    /** 带 groupId / code 的组:groupId 是首选身份,code 是没有 id 时的第二顺位 */
    @SafeVarargs
    private static Map<String, Object> group(Long groupId, String code, String name,
                                             Map<String, Object>... items) {
        Map<String, Object> row = group(name, items);
        if (groupId != null) {
            row.put("groupId", groupId);
        }
        if (code != null) {
            row.put("code", code);
        }
        return row;
    }

    private static Map<String, Object> body(List<Map<String, Object>> groups) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("name", "测试套餐");
        dto.put("groups", groups);
        return dto;
    }

    /* ==================== 造库里结构(selectOwnedStructure 的扁平行) ==================== */

    /** 空组的行(LEFT JOIN 没配上项时 item 列全为 null) */
    private static OwnedStructureRow groupRow(Long groupId, String groupCode, String groupName) {
        OwnedStructureRow row = new OwnedStructureRow();
        row.setGroupId(groupId);
        row.setGroupCode(groupCode);
        row.setGroupName(groupName);
        row.setGroupSort(1);
        row.setGroupDeleted(0);
        return row;
    }

    /** 组 + 一项的扁平行;同一组有几项就造几行(组列在每行重复,handler 只取第一份) */
    private static OwnedStructureRow itemRow(Long groupId, String groupCode, String groupName,
                                             Long itemId, String itemCode, String itemName) {
        OwnedStructureRow row = groupRow(groupId, groupCode, groupName);
        row.setItemId(itemId);
        row.setItemCode(itemCode);
        row.setItemName(itemName);
        row.setUnit("cm");
        row.setRefRange("—");
        row.setResultType(1);
        row.setItemSort(1);
        row.setItemDeleted(0);
        return row;
    }

    @SafeVarargs
    private static List<OwnedStructureRow> rows(OwnedStructureRow... rows) {
        return List.of(rows);
    }

    /** 结构 + 关联的默认桩:两个查询每次保存都会打 */
    private void givenStructure(List<OwnedStructureRow> rows, List<Long> linkedGroupIds) {
        given(packageMapper.selectOwnedStructure(PKG, CODE_PATTERN)).willReturn(rows);
        given(packageMapper.selectPackageGroupIds(PKG)).willReturn(linkedGroupIds);
    }

    /* ==================== 用例 ==================== */

    @Test
    @DisplayName("结构与库一致:一条 insert 都不打,只原地 update,并保留已有组关联")
    void identicalStructureOnlyUpdates() {
        givenStructure(rows(
                itemRow(101L, "PKG5_G1", "一般检查", 1001L, "PKG5_G1_I1", "身高"),
                itemRow(101L, "PKG5_G1", "一般检查", 1002L, "PKG5_G1_I2", "体重")
        ), List.of(101L));

        // 不带 groupId,走 code 匹配(脚本 / 旧前端只有 code)
        handler.afterUpdate(pkg(), body(List.of(
                group(null, "PKG5_G1", "一般检查", item("身高"), item("体重"))
        )));

        verify(packageMapper).updateGroup(101L, "一般检查", 1);
        verify(packageMapper).updateItem(1001L, "身高", "PKG5_G1_I1", "", "", 1, 1);
        verify(packageMapper).updateItem(1002L, "体重", "PKG5_G1_I2", "", "", 1, 2);

        verify(packageMapper, never()).insertGroup(anyString(), anyString(), anyInt());
        verify(packageMapper, never()).insertItem(anyLong(), anyString(), anyString(), anyString(),
                anyString(), anyInt(), anyInt());
        verify(packageMapper, never()).insertPackageGroup(anyLong(), anyLong(), anyInt());
        verify(packageMapper, never()).softDeleteItemsByIds(any());
        verify(packageMapper, never()).softDeleteGroupsByIds(any());
        verify(packageMapper, never()).deleteLinksByGroupIds(anyLong(), any());
        verifyNoInteractions(packageItemStateMapper);
    }

    @Test
    @DisplayName("改一个项的名字:复用原 id 原地 update,不 insert、不删")
    void renameItemReusesId() {
        givenStructure(rows(
                itemRow(101L, "PKG5_G1", "一般检查", 1001L, "PKG5_G1_I1", "身高"),
                itemRow(101L, "PKG5_G1", "一般检查", 1002L, "PKG5_G1_I2", "体重")
        ), List.of(101L));

        handler.afterUpdate(pkg(), body(List.of(
                group(101L, null, "一般检查", item("身高"), item("血压"))
        )));

        // 第 2 个位置按 item code 对上"体重"那一行,id 1002 不变
        verify(packageMapper).updateItem(1002L, "血压", "PKG5_G1_I2", "", "", 1, 2);
        verify(packageMapper, times(2)).updateItem(anyLong(), anyString(), anyString(), anyString(),
                anyString(), anyInt(), anyInt());
        verify(packageMapper, never()).insertItem(anyLong(), anyString(), anyString(), anyString(),
                anyString(), anyInt(), anyInt());
        verifyNoInteractions(packageItemStateMapper);
    }

    @Test
    @DisplayName("dto 比库里多一项(末尾新增):只 insert 这一项,其余仍走 update")
    void appendItemInsertsOnlyTheNewOne() {
        givenStructure(rows(
                itemRow(101L, "PKG5_G1", "一般检查", 1001L, "PKG5_G1_I1", "身高"),
                itemRow(101L, "PKG5_G1", "一般检查", 1002L, "PKG5_G1_I2", "体重")
        ), List.of(101L));

        handler.afterUpdate(pkg(), body(List.of(
                group(101L, null, "一般检查", item("身高"), item("体重"), item("血糖"))
        )));

        verify(packageMapper).insertItem(101L, "血糖", "PKG5_G1_I3", "", "", 1, 3);
        verify(packageMapper, times(2)).updateItem(anyLong(), anyString(), anyString(), anyString(),
                anyString(), anyInt(), anyInt());
        verify(packageMapper, never()).insertGroup(anyString(), anyString(), anyInt());
        verify(packageMapper, never()).softDeleteItemsByIds(any());
    }

    @Test
    @DisplayName("dto 比库里少一项:逻辑删该项,并按同一批 item_id 清掉悬空例外")
    void removedItemIsSoftDeletedAndStatesCleared() {
        givenStructure(rows(
                itemRow(101L, "PKG5_G1", "一般检查", 1001L, "PKG5_G1_I1", "身高"),
                itemRow(101L, "PKG5_G1", "一般检查", 1002L, "PKG5_G1_I2", "体重"),
                itemRow(101L, "PKG5_G1", "一般检查", 1003L, "PKG5_G1_I3", "血压")
        ), List.of(101L));

        handler.afterUpdate(pkg(), body(List.of(
                group(101L, null, "一般检查", item("身高"), item("体重"))
        )));

        ArgumentCaptor<Collection<Long>> deletedItems = ArgumentCaptor.forClass(Collection.class);
        verify(packageMapper).softDeleteItemsByIds(deletedItems.capture());
        assertThat(deletedItems.getValue()).containsExactly(1003L);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Long>> clearedStates = ArgumentCaptor.forClass(Collection.class);
        verify(packageItemStateMapper).deleteByItemIds(clearedStates.capture());
        // 同一批 id,一条 SQL 清例外,不留悬空行
        assertThat(clearedStates.getValue()).containsExactly(1003L);

        // 新实现对"删项"只用逻辑删,不再走旧的物理删除
        verify(packageMapper, never()).deleteItemsByGroupIds(any());
        verify(packageMapper, never()).deleteGroupsByIds(any());
        verify(packageMapper, never()).deletePackageGroupLinks(anyLong());
    }

    @Test
    @DisplayName("dto 少一个组:整组逻辑删 + 只删该组的关联,组内项一并逻辑删并清例外")
    void removedGroupIsSoftDeletedWithItsItems() {
        givenStructure(rows(
                itemRow(101L, "PKG5_G1", "一般检查", 1001L, "PKG5_G1_I1", "身高"),
                groupRow(102L, "PKG5_G2", "影像检查"),
                itemRow(102L, "PKG5_G2", "影像检查", 2001L, "PKG5_G2_I1", "胸片")
        ), List.of(101L, 102L));

        handler.afterUpdate(pkg(), body(List.of(
                group(101L, null, "一般检查", item("身高"))
        )));

        // 只解除 102 这一条关联;101 保留
        verify(packageMapper).deleteLinksByGroupIds(PKG, List.of(102L));
        verify(packageMapper).softDeleteGroupsByIds(List.of(102L));

        ArgumentCaptor<Collection<Long>> deletedItems = ArgumentCaptor.forClass(Collection.class);
        verify(packageMapper).softDeleteItemsByIds(deletedItems.capture());
        assertThat(deletedItems.getValue()).containsExactly(2001L);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Long>> clearedStates = ArgumentCaptor.forClass(Collection.class);
        verify(packageItemStateMapper).deleteByItemIds(clearedStates.capture());
        assertThat(clearedStates.getValue()).containsExactly(2001L);

        // 101 仍在 dto 里:只 update,不能出现在删除调用里
        verify(packageMapper).updateGroup(101L, "一般检查", 1);
        verify(packageMapper).updateLinkSort(PKG, 101L, 1);
        verify(packageMapper, never()).updateGroup(eq(102L), anyString(), anyInt());
        // 旧实现按套餐全删关联,会连共享组一起删 —— 新实现绝不能再调
        verify(packageMapper, never()).deletePackageGroupLinks(anyLong());
    }

    @Test
    @DisplayName("共享组出现在 dto 里:只 updateLinkSort 保关联,绝不改内容、绝不复制专属组")
    void sharedGroupIsOnlyReordered() {
        givenStructure(rows(
                itemRow(101L, "PKG5_G1", "血液检查", 1001L, "PKG5_G1_I1", "身高")
        ), List.of(101L, 900L));

        handler.afterUpdate(pkg(), body(List.of(
                // 共享组:code 不以 PKG5_G 开头(生产里由 SQL 前缀过滤,不会出现在 selectOwnedStructure)
                group(900L, "GENERAL", "一般检查", item("胸片"), item("血压")),
                group(101L, null, "血液检查", item(1001L, "身高"))
        )));

        // 共享组只调它在本套餐里的顺序
        verify(packageMapper).updateLinkSort(PKG, 900L, 1);
        // 专属组照常原地更新
        verify(packageMapper).updateGroup(101L, "血液检查", 2);
        verify(packageMapper).updateLinkSort(PKG, 101L, 2);

        verify(packageMapper, never()).updateGroup(eq(900L), anyString(), anyInt());
        verify(packageMapper, never()).insertGroup(anyString(), anyString(), anyInt());
        // 共享组的 items 必须被忽略:既不 insert 副本,也不 update 共享组里的项
        verify(packageMapper, never()).insertItem(anyLong(), anyString(), anyString(), anyString(),
                anyString(), anyInt(), anyInt());
        verify(packageMapper, never()).insertPackageGroup(anyLong(), anyLong(), anyInt());
        verify(packageMapper, never()).softDeleteGroupsByIds(any());
        verify(packageMapper, never()).deleteLinksByGroupIds(anyLong(), any());
        verify(packageMapper, never()).deletePackageGroupLinks(anyLong());
        verifyNoInteractions(packageItemStateMapper);
    }

    @Test
    @DisplayName("共享组不在 dto 里 = 取消引用:只删关联,不删共享组本体")
    void missingSharedGroupLinkIsRemovedButGroupKept() {
        givenStructure(rows(
                itemRow(101L, "PKG5_G1", "血液检查", 1001L, "PKG5_G1_I1", "身高")
        ), List.of(101L, 900L));

        handler.afterUpdate(pkg(), body(List.of(
                group(101L, null, "血液检查", item(1001L, "身高"))
        )));

        // 共享组 900 这次没出现 → 删它和本套餐的关联
        verify(packageMapper).deleteLinksByGroupIds(PKG, List.of(900L));
        // 组是共享的,别的套餐还在用:只删关联,绝不删组本体
        verify(packageMapper, never()).softDeleteGroupsByIds(any());
        verify(packageMapper, never()).deletePackageGroupLinks(anyLong());
        verify(packageMapper, never()).updateGroup(eq(900L), anyString(), anyInt());
        // 专属组 101 照常更新,不因为"有共享组要处理"被误删
        verify(packageMapper).updateGroup(101L, "血液检查", 1);
        verify(packageMapper, never()).softDeleteItemsByIds(any());
        verifyNoInteractions(packageItemStateMapper);
    }

    @Test
    @DisplayName("组已存在且已有关联:只 updateLinkSort,不 insertPackageGroup(sub_price 不被冲成 0)")
    void existingLinkKeepsSubPrice() {
        givenStructure(rows(
                itemRow(101L, "PKG5_G1", "一般检查", 1001L, "PKG5_G1_I1", "身高")
        ), List.of(101L));

        handler.afterUpdate(pkg(), body(List.of(
                group(101L, null, "一般检查", item("身高"))
        )));

        verify(packageMapper).updateLinkSort(PKG, 101L, 1);
        verify(packageMapper, never()).insertPackageGroup(anyLong(), anyLong(), anyInt());
        verify(packageMapper, never()).insertGroup(anyString(), anyString(), anyInt());
    }

    @Test
    @DisplayName("历史脏数据 code 为 null:同组内按 name 对齐,update 时补写规范 code,不 insert")
    void nullItemCodeMatchedByNameAndBackfilled() {
        givenStructure(rows(
                itemRow(101L, "PKG5_G1", "一般检查", 1001L, null, "身高")
        ), List.of(101L));

        handler.afterUpdate(pkg(), body(List.of(
                group(null, "PKG5_G1", "一般检查", item("身高"))
        )));

        verify(packageMapper).updateItem(1001L, "身高", "PKG5_G1_I1", "", "", 1, 1);
        verify(packageMapper, never()).insertItem(anyLong(), anyString(), anyString(), anyString(),
                anyString(), anyInt(), anyInt());
    }

    @Test
    @DisplayName("历史脏数据 code 为空串(DDL 是 NOT NULL):同样按 name 兜底并补 code")
    void blankItemCodeMatchedByNameAndBackfilled() {
        givenStructure(rows(
                itemRow(101L, "PKG5_G1", "一般检查", 1001L, "", "身高")
        ), List.of(101L));

        handler.afterUpdate(pkg(), body(List.of(
                group(null, "PKG5_G1", "一般检查", item("身高"))
        )));

        verify(packageMapper).updateItem(1001L, "身高", "PKG5_G1_I1", "", "", 1, 1);
        verify(packageMapper, never()).insertItem(anyLong(), anyString(), anyString(), anyString(),
                anyString(), anyInt(), anyInt());
    }

    @Test
    @DisplayName("dto 项带 itemId 且组内重排序:按 id 对上原行,id 与 code 都不变,只改 sort")
    void reorderedItemsKeepIdAndCode() {
        givenStructure(rows(
                itemRow(101L, "PKG5_G1", "一般检查", 1001L, "PKG5_G1_I1", "身高"),
                itemRow(101L, "PKG5_G1", "一般检查", 1002L, "PKG5_G1_I2", "体重")
        ), List.of(101L));

        handler.afterUpdate(pkg(), body(List.of(
                group(101L, null, "一般检查", item(1002L, "体重"), item(1001L, "身高"))
        )));

        // 体重仍在原 id / 原 code 上,只是 sort 从 2 变成 1
        verify(packageMapper).updateItem(1002L, "体重", "PKG5_G1_I2", "", "", 1, 1);
        verify(packageMapper).updateItem(1001L, "身高", "PKG5_G1_I1", "", "", 1, 2);
        verify(packageMapper, never()).insertItem(anyLong(), anyString(), anyString(), anyString(),
                anyString(), anyInt(), anyInt());
        verify(packageMapper, never()).softDeleteItemsByIds(any());
    }

    @Test
    @DisplayName("新建专属组:code 取现有最大序号 + 1(不是 dto 位置号),避开被删组占着的 code")
    void newOwnedGroupUsesMaxSeqPlusOne() {
        // 库里已有 G1 / G3(G2 曾经删过,序号不连续)
        givenStructure(rows(
                itemRow(101L, "PKG5_G1", "一般检查", 1001L, "PKG5_G1_I1", "身高"),
                itemRow(103L, "PKG5_G3", "影像检查", 3001L, "PKG5_G3_I1", "胸片")
        ), List.of(101L, 103L));
        given(packageMapper.lastInsertId()).willReturn(104L);

        handler.afterUpdate(pkg(), body(List.of(
                group(101L, null, "一般检查", item(1001L, "身高")),
                group(103L, null, "影像检查", item(3001L, "胸片")),
                group(null, null, "化验检查", item("血常规"))
        )));

        // 第 3 个位置若用位置号会拼出 PKG5_G3(撞唯一键),这里必须是 G4
        verify(packageMapper).insertGroup("化验检查", "PKG5_G4", 3);
        verify(packageMapper).insertPackageGroup(PKG, 104L, 3);
        verify(packageMapper).insertItem(104L, "血常规", "PKG5_G4_I1", "", "", 1, 1);
        // 已有两组只更新,不能被当成新组
        verify(packageMapper).updateGroup(101L, "一般检查", 1);
        verify(packageMapper).updateGroup(103L, "影像检查", 2);
        verify(packageMapper, times(1)).insertGroup(anyString(), anyString(), anyInt());
        verify(packageMapper, never()).softDeleteGroupsByIds(any());
    }
}
