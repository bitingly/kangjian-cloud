package com.kangjian.cloud.admin.handler;

import com.kangjian.cloud.admin.mapper.AdminReferenceMapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.product.category.mapper.CategoryMapper;
import com.kangjian.cloud.product.pkg.cache.PackageCacheService;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageItemStateMapper;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.pkg.vo.GroupCodeVo;
import com.kangjian.cloud.product.schedule.service.ScheduleStockService;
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
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 套餐保存的外壳行为:缓存失效、结构是否被动、引用校验的兜底。
 *
 * <p>引用语义的细节(补关联 / 取消引用 / 重排序 / 幂等)在
 * {@link AdminPackageSaveGroupsTest} 里钉;本类只管「改任何东西都要失效缓存」
 * 「不传 groups 不动结构」「上限拦截」这类与具体语义无关的外壳。
 *
 * <p><b>为什么重写</b>:老用例断言的是「建 2 个组、3 个检查项」这类写时复制行为,
 * 专属组取消后已不存在。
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

    /** 项级例外表:结构保存不再碰它(删项时清例外已随专属组取消),注入只为不 NPE */
    @Mock
    private PackageItemStateMapper packageItemStateMapper;

    /** 删除前的跨表引用校验 + 删除后的级联清理 */
    @Mock
    private AdminReferenceMapper referenceMapper;

    /** 级联删号源后失效 Redis 余量 */
    @Mock
    private ScheduleStockService scheduleStockService;

    @InjectMocks
    private AdminPackageHandler handler;

    private PackageEntity pkg(Long id) {
        PackageEntity e = new PackageEntity();
        e.setId(id);
        return e;
    }

    /** 引用一个字典组:groupId 是唯一身份;items 只是回显,后端忽略 */
    private static Map<String, Object> group(Long groupId, String name) {
        Map<String, Object> g = new LinkedHashMap<>();
        g.put("groupId", groupId);
        g.put("name", name);
        g.put("items", List.of(Map.of("name", "身高体重")));
        return g;
    }

    private static Map<String, Object> body(List<Map<String, Object>> groups) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("name", "测试套餐");
        dto.put("groups", groups);
        return dto;
    }

    private static GroupCodeVo codeVo(Long id, String code) {
        GroupCodeVo vo = new GroupCodeVo();
        vo.setId(id);
        vo.setCode(code);
        return vo;
    }

    @Test
    @DisplayName("新增套餐:引用两个组 → 补两条关联,零 insert 组/项")
    void insertReferencesGroups() {
        given(packageMapper.selectPackageGroupIds(7L)).willReturn(List.of());
        given(packageMapper.selectGroupCodes(any()))
                .willReturn(List.of(codeVo(11L, "GENERAL"), codeVo(12L, "BLOOD")));

        handler.afterInsert(pkg(7L), body(List.of(
                group(11L, "一般检查"),
                group(12L, "化验检查")
        )));

        verify(packageMapper).insertPackageGroup(7L, 11L, 1);
        verify(packageMapper).insertPackageGroup(7L, 12L, 2);
        verify(packageCacheService).evictDetailAfterCommit(7L);
    }

    @Test
    @DisplayName("只改基本信息不传 groups 时不动结构")
    void keepStructureWhenGroupsMissing() {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("name", "只改名字");

        handler.afterUpdate(pkg(9L), dto);

        verify(packageMapper, never()).selectPackageGroupIds(anyLong());
        verify(packageMapper, never()).deletePackageGroupLinks(anyLong());
        verify(packageMapper, never()).insertPackageGroup(anyLong(), anyLong(), anyInt());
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
            groups.add(group(100L + i, "组" + i));
        }

        assertThatThrownBy(() -> handler.afterInsert(pkg(10L), body(groups)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("最多");

        verify(packageMapper, never()).insertPackageGroup(anyLong(), anyLong(), anyInt());
    }

    @Test
    @DisplayName("★ 取消引用只删关联:绝不按套餐全删、绝不删组本体")
    void unlinkNeverDeletesGroups() {
        given(packageMapper.selectPackageGroupIds(5L)).willReturn(List.of(101L, 102L, 103L));
        given(packageMapper.selectGroupCodes(any())).willReturn(List.of(codeVo(101L, "GENERAL")));

        handler.afterUpdate(pkg(5L), body(List.of(group(101L, "一般检查"))));

        // 102 / 103 这次没出现 → 取消引用,只删关联
        verify(packageMapper).deleteLinksByGroupIds(5L, List.of(102L, 103L));
        // 按套餐全删会把仍要保留的 101 一起删掉 —— 绝不能调
        verify(packageMapper, never()).deletePackageGroupLinks(anyLong());
    }

    @Test
    @DisplayName("引用不存在的组:报错且不写库")
    void rejectUnknownGroup() {
        given(packageMapper.selectGroupCodes(any())).willReturn(List.of(codeVo(101L, "GENERAL")));

        assertThatThrownBy(() -> handler.afterInsert(pkg(11L), body(List.of(group(999L, "幽灵组")))))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("检查组不存在或已删除");

        verify(packageMapper, never()).insertPackageGroup(anyLong(), anyLong(), anyInt());
    }
}
