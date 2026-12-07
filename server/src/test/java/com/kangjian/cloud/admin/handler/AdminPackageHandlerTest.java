package com.kangjian.cloud.admin.handler;

import com.kangjian.cloud.common.exception.BizException;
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

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 套餐检查组结构的保存逻辑。
 *
 * 只测编排(该建几组、几项、空组跳过、超限拦截、不传 groups 不动结构),
 * 具体 SQL 是否合法在 MySQL 上单独验过,这里不重复造数据库。
 */
@ExtendWith(MockitoExtension.class)
class AdminPackageHandlerTest {

    @Mock
    private PackageMapper packageMapper;

    @Mock
    private CategoryMapper categoryMapper;

    /** 套餐详情缓存的失效入口:写操作后必须被调用,否则 C 端会读 30 分钟旧数据 */
    @Mock
    private PackageCacheService packageCacheService;

    /**
     * 项级例外表。结构保存不碰它,但逻辑删项时要按 item_id 清例外
     * ({@code deleteByItemIds}),所以必须注入 —— 不注入就是 NPE。
     * 例外本身的行为在 {@code AdminPackageItemStatesTest} 里测。
     */
    @Mock
    private PackageItemStateMapper packageItemStateMapper;

    @InjectMocks
    private AdminPackageHandler handler;

    private PackageEntity pkg(Long id) {
        PackageEntity e = new PackageEntity();
        e.setId(id);
        return e;
    }

    /** 造一个前端提交结构:{name, items:[{name, note}]} */
    private static Map<String, Object> group(String name, String... itemNames) {
        Map<String, Object> g = new LinkedHashMap<>();
        g.put("name", name);
        List<Map<String, Object>> items = new ArrayList<>();
        for (String n : itemNames) {
            Map<String, Object> it = new LinkedHashMap<>();
            it.put("name", n);
            it.put("note", "");
            items.add(it);
        }
        g.put("items", items);
        return g;
    }

    private static Map<String, Object> body(List<Map<String, Object>> groups) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("name", "测试套餐");
        dto.put("groups", groups);
        return dto;
    }

    @Test
    @DisplayName("两组三项:建 2 个组、2 条套餐关联、3 个检查项")
    void createStructure() {
        given(packageMapper.selectPackageGroupIds(anyLong())).willReturn(List.of());
        given(packageMapper.lastInsertId()).willReturn(11L, 12L);

        Map<String, Object> dto = body(List.of(
                group("一般检查", "身高体重", "血压"),
                group("化验检查", "血常规")
        ));

        handler.afterInsert(pkg(7L), dto);

        verify(packageMapper, times(2)).insertGroup(anyString(), anyString(), anyInt());
        verify(packageMapper, times(2)).insertPackageGroup(eq(7L), anyLong(), anyInt());
        // 签名跟着 insertItem(groupId, name, code, unit, refRange, resultType, sort) 走,
        // 这里有 7 个参数(早先 5 参的旧签名已随"检查项库/结果类型"那次提交改成 7 参)
        verify(packageMapper, times(3)).insertItem(anyLong(), anyString(), anyString(), anyString(),
                anyString(), anyInt(), anyInt());
        // 新建场景没有旧组,不该走到删除
        verify(packageMapper, never()).deleteItemsByGroupIds(anyList());
    }

    @Test
    @DisplayName("没有检查项的组不落库")
    void skipEmptyGroup() {
        given(packageMapper.selectPackageGroupIds(anyLong())).willReturn(List.of());
        given(packageMapper.lastInsertId()).willReturn(21L);

        Map<String, Object> dto = body(List.of(
                group("空组"),
                group("一般检查", "身高体重")
        ));

        handler.afterInsert(pkg(8L), dto);

        verify(packageMapper, times(1)).insertGroup(anyString(), anyString(), anyInt());
        verify(packageMapper, times(1)).insertItem(anyLong(), anyString(), anyString(), anyString(),
                anyString(), anyInt(), anyInt());
    }

    @Test
    @DisplayName("只改基本信息不传 groups 时不动结构")
    void keepStructureWhenGroupsMissing() {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("name", "只改名字");

        handler.afterUpdate(pkg(9L), dto);

        verify(packageMapper, never()).selectPackageGroupIds(anyLong());
        verify(packageMapper, never()).deletePackageGroupLinks(anyLong());
        verify(packageMapper, never()).insertGroup(anyString(), anyString(), anyInt());
    }

    @Test
    @DisplayName("改基本信息后失效套餐详情缓存")
    void evictDetailCacheAfterUpdate() {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("name", "只改名字");

        handler.afterUpdate(pkg(9L), dto);

        // 上下架/改价格也走 update,所以这里必须失效,否则 C 端要等 TTL 到期才看得到新数据
        verify(packageCacheService).evictDetailAfterCommit(9L);
    }

    @Test
    @DisplayName("删除后失效套餐详情缓存")
    void evictDetailCacheAfterDelete() {
        handler.afterDelete(pkg(12L));

        verify(packageCacheService).evictDetailAfterCommit(12L);
    }

    @Test
    @DisplayName("组数超过上限直接拒绝,不写库")
    void rejectTooManyGroups() {
        List<Map<String, Object>> groups = new ArrayList<>();
        for (int i = 0; i < 51; i++) {
            groups.add(group("组" + i, "项" + i));
        }

        assertThatThrownBy(() -> handler.afterInsert(pkg(10L), body(groups)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("最多");

        verify(packageMapper, never()).insertGroup(anyString(), anyString(), anyInt());
    }

    @Test
    @DisplayName("更新结构不再走旧的批量物理删除:三个旧方法一条都不该被调用")
    void neverUsesBulkPhysicalDelete() {
        // 库里一个专属组 101;102 / 103 是共享组(不在 code 前缀内,selectOwnedStructure 不会返回)
        OwnedStructureRow owned = new OwnedStructureRow();
        owned.setGroupId(101L);
        owned.setGroupCode("PKG5_G1");
        owned.setGroupName("一般检查");
        owned.setGroupDeleted(0);
        owned.setItemId(201L);
        owned.setItemCode("PKG5_G1_I1");
        owned.setItemName("身高体重");
        owned.setItemDeleted(0);

        given(packageMapper.selectOwnedStructure(5L, "PKG5!_G%")).willReturn(List.of(owned));
        given(packageMapper.selectPackageGroupIds(5L)).willReturn(List.of(101L, 102L, 103L));

        // 带 code 回传,让专属组 101 能被认出来(前端新版本带 groupId,脚本只有 code)
        Map<String, Object> dtoGroup = group("一般检查", "身高体重");
        dtoGroup.put("code", "PKG5_G1");

        handler.afterUpdate(pkg(5L), body(List.of(dtoGroup)));

        verify(packageMapper).updateGroup(101L, "一般检查", 1);

        // 102 / 103 这次没出现在 dto 里 → 共享组取消引用,只删关联
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Long>> removedLinks = ArgumentCaptor.forClass(Collection.class);
        verify(packageMapper).deleteLinksByGroupIds(eq(5L), removedLinks.capture());
        assertThat(removedLinks.getValue()).containsExactlyInAnyOrder(102L, 103L);

        // 旧实现的三条批量物理删除:全部下线
        verify(packageMapper, never()).deletePackageGroupLinks(anyLong());
        verify(packageMapper, never()).deleteItemsByGroupIds(anyList());
        verify(packageMapper, never()).deleteGroupsByIds(anyList());
    }

    @Test
    @DisplayName("检查项名称超长直接报错,不静默截断")
    void rejectTooLongItemName() {
        given(packageMapper.selectPackageGroupIds(anyLong())).willReturn(List.of());
        String longName = "项".repeat(101);

        assertThatThrownBy(() -> handler.afterInsert(pkg(11L), body(List.of(group("组", longName)))))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("检查项名称");
    }
}
