package com.kangjian.cloud.admin.handler;

import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.product.group.entity.GroupEntity;
import com.kangjian.cloud.product.group.mapper.GroupMapper;
import com.kangjian.cloud.product.item.mapper.ItemMapper;
import com.kangjian.cloud.product.pkg.cache.PackageCacheService;
import com.kangjian.cloud.product.pkg.mapper.PackageItemStateMapper;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * 检查组删除的级联语义:{@code GroupAdminHandler#beforeDelete} + {@code afterDelete}。
 *
 * <p><b>为什么加这个测试</b>:老行为是「组下还有项就拒绝」,运营要先把项一个个删光才能删组
 * (20 项的组要点 21 次)。改成级联后,必须钉住两件事:
 * <ol>
 *   <li>组内项<b>确实</b>跟着一起逻辑删,且指向它们的项级例外被清掉(否则留悬空行);</li>
 *   <li>跨套餐影响<b>仍然拦住</b> —— 组被套餐引用、组内项被别的套餐登记为「加项」,
 *       这两种会静默改掉别的套餐内容,级联也不能替人做这个决定。</li>
 * </ol>
 *
 * <p>只测 Handler 的编排:Mapper 全 mock,SQL 合法性在 MySQL 上单独验。
 */
@ExtendWith(MockitoExtension.class)
class GroupAdminHandlerDeleteTest {

    private static final Long GROUP_ID = 7L;

    @Mock
    private GroupMapper groupMapper;
    @Mock
    private ItemMapper itemMapper;
    @Mock
    private PackageMapper packageMapper;
    @Mock
    private PackageItemStateMapper packageItemStateMapper;
    @Mock
    private PackageCacheService packageCacheService;

    @InjectMocks
    private GroupAdminHandler handler;

    private static GroupEntity group() {
        GroupEntity g = new GroupEntity();
        g.setId(GROUP_ID);
        g.setName("一般检查");
        g.setCode("GENERAL");
        return g;
    }

    @Test
    @DisplayName("组内项一键级联删除,并清掉指向它们的项级例外")
    void delete_cascadesItemsAndStates() {
        given(packageMapper.countPackagesUsingGroup(GROUP_ID)).willReturn(0L);
        given(packageMapper.countPackagesAddingItemsOfGroup(GROUP_ID)).willReturn(0L);
        given(itemMapper.selectIdsByGroupId(GROUP_ID)).willReturn(List.of(101L, 102L, 103L));

        handler.beforeDelete(group());
        handler.afterDelete(group());

        // 项被逻辑删,不是物理删:历史报告 / 体检记录关联的行要留着
        verify(itemMapper).softDeleteByGroupId(GROUP_ID);
        // 例外按 item_id 清,不能留悬空行(既占 uk_pkg_item 又让例外条数虚高)
        verify(packageItemStateMapper).deleteByItemIds(List.of(101L, 102L, 103L));
        verify(packageCacheService).evictAllAfterCommit();
    }

    @Test
    @DisplayName("必须先取 item id 再删项:删完就查不到了")
    void delete_readsItemIdsBeforeSoftDelete() {
        given(packageMapper.countPackagesUsingGroup(GROUP_ID)).willReturn(0L);
        given(packageMapper.countPackagesAddingItemsOfGroup(GROUP_ID)).willReturn(0L);
        given(itemMapper.selectIdsByGroupId(GROUP_ID)).willReturn(List.of(101L));

        handler.beforeDelete(group());
        handler.afterDelete(group());

        inOrder(itemMapper).verify(itemMapper).selectIdsByGroupId(GROUP_ID);
        inOrder(itemMapper).verify(itemMapper).softDeleteByGroupId(GROUP_ID);
    }

    @Test
    @DisplayName("空组删除:不调 deleteByItemIds(空 IN 列表在部分方言下会报语法错)")
    void delete_groupWithoutItems_skipsStateCleanup() {
        given(packageMapper.countPackagesUsingGroup(GROUP_ID)).willReturn(0L);
        given(packageMapper.countPackagesAddingItemsOfGroup(GROUP_ID)).willReturn(0L);
        given(itemMapper.selectIdsByGroupId(GROUP_ID)).willReturn(List.of());

        handler.beforeDelete(group());
        handler.afterDelete(group());

        verify(itemMapper).softDeleteByGroupId(GROUP_ID);
        verify(packageItemStateMapper, never()).deleteByItemIds(any());
        verify(packageCacheService).evictAllAfterCommit();
    }

    @Test
    @DisplayName("组仍被套餐引用:拒绝,不级联")
    void delete_rejectsWhenReferencedByPackage() {
        given(packageMapper.countPackagesUsingGroup(GROUP_ID)).willReturn(3L);

        assertThatThrownBy(() -> handler.beforeDelete(group()))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("3 个套餐引用");

        verifyNoInteractions(itemMapper, packageItemStateMapper);
    }

    @Test
    @DisplayName("组内项被别的套餐登记为「加项」:拒绝,不级联")
    void delete_rejectsWhenItemsAddedByOtherPackage() {
        // 组本身没被任何套餐引用,但组里的项被别的套餐登记成了加项 ——
        // 加项不要求项所属组在本套餐内,所以这条必须单独拦
        given(packageMapper.countPackagesUsingGroup(GROUP_ID)).willReturn(0L);
        given(packageMapper.countPackagesAddingItemsOfGroup(GROUP_ID)).willReturn(2L);

        assertThatThrownBy(() -> handler.beforeDelete(group()))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("2 个套餐登记为「加项」");

        verifyNoInteractions(itemMapper, packageItemStateMapper);
    }
}
