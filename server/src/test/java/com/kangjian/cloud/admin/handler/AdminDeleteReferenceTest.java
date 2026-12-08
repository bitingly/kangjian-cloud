package com.kangjian.cloud.admin.handler;

import com.kangjian.cloud.admin.mapper.AdminReferenceMapper;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.product.category.entity.CategoryEntity;
import com.kangjian.cloud.product.category.mapper.CategoryMapper;
import com.kangjian.cloud.product.coupon.entity.CouponEntity;
import com.kangjian.cloud.product.coupon.mapper.CouponMapper;
import com.kangjian.cloud.product.pkg.cache.PackageCacheService;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageItemStateMapper;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.pkg.service.PackageCountResolver;
import com.kangjian.cloud.product.schedule.entity.ScheduleEntity;
import com.kangjian.cloud.product.schedule.mapper.ScheduleMapper;
import com.kangjian.cloud.product.schedule.service.ScheduleStockService;
import com.kangjian.cloud.product.store.entity.StoreEntity;
import com.kangjian.cloud.product.store.mapper.StoreMapper;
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
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * 「删除前引用校验」的统一语义:历史业务数据引用 → 拒绝;配置 / 临时数据引用 → 级联清理。
 *
 * <p><b>为什么加这个测试</b>:这四个域(套餐 / 门店 / 分类 / 优惠券)原先的删除是「什么都不查,
 * 直接删」—— 套餐正被 66 笔订单、22 张预约引用,删完历史订单的 {@code package_id} 全部悬空。
 * 与「检查组被引用就拒绝」是同一个问题的另一面。
 *
 * <p>只测 Handler 的编排:Mapper 全 mock,SQL 合法性在 MySQL 上单独验。
 */
@ExtendWith(MockitoExtension.class)
class AdminDeleteReferenceTest {

    /* ==================== 套餐 ==================== */

    @Mock
    private PackageMapper packageMapper;
    @Mock
    private CategoryMapper categoryMapper;
    @Mock
    private PackageItemStateMapper packageItemStateMapper;
    @Mock
    private PackageCountResolver packageCountResolver;
    @Mock
    private PackageCacheService packageCacheService;
    @Mock
    private AdminReferenceMapper referenceMapper;
    @Mock
    private ScheduleStockService scheduleStockService;

    @InjectMocks
    private AdminPackageHandler packageHandler;

    private static PackageEntity pkg(Long id) {
        PackageEntity e = new PackageEntity();
        e.setId(id);
        return e;
    }

    @Test
    @DisplayName("套餐被订单购买:拒绝删除,并提示改用「下线」")
    void package_rejectedWhenOrdered() {
        given(referenceMapper.countOrderItemsByPackage(1L)).willReturn(66L);

        assertThatThrownBy(() -> packageHandler.beforeDelete(pkg(1L)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("66 笔订单")
                .hasMessageContaining("下线");

        // 拒绝时不该再往下查预约 —— 第一道就拦住了
        verify(referenceMapper, never()).countAppointmentsByPackage(any());
    }

    @Test
    @DisplayName("套餐无订单但有预约:仍然拒绝")
    void package_rejectedWhenAppointed() {
        given(referenceMapper.countOrderItemsByPackage(1L)).willReturn(0L);
        given(referenceMapper.countAppointmentsByPackage(1L)).willReturn(22L);

        assertThatThrownBy(() -> packageHandler.beforeDelete(pkg(1L)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("22 张预约");
    }

    @Test
    @DisplayName("套餐无人买过:允许删除,并级联清掉号源 / 购物车 / 关联表")
    void package_cascadesConfigData() {
        given(referenceMapper.countOrderItemsByPackage(1L)).willReturn(0L);
        given(referenceMapper.countAppointmentsByPackage(1L)).willReturn(0L);
        given(referenceMapper.selectScheduleIdsByPackage(1L)).willReturn(List.of(101L, 102L));

        packageHandler.beforeDelete(pkg(1L));
        packageHandler.afterDelete(pkg(1L));

        verify(referenceMapper).deleteSchedulesByPackage(1L);
        verify(referenceMapper).deleteCartsByPackage(1L);
        verify(referenceMapper).deleteStorePackagesByPackage(1L);
        verify(referenceMapper).deletePackageGroupLinks(1L);
        verify(referenceMapper).deleteItemStatesByPackage(1L);
        // 号源删了,Redis 余量必须逐个失效,否则用户还能按旧余量约到已删除套餐的号
        verify(scheduleStockService).evictAfterCommit(101L);
        verify(scheduleStockService).evictAfterCommit(102L);
        verify(packageCacheService).evictDetailAfterCommit(1L);
    }

    /* ==================== 门店 ==================== */

    @Mock
    private StoreMapper storeMapper;
    @Mock
    private com.kangjian.cloud.admin.mapper.DeptMapper deptMapper;
    @Mock
    private com.kangjian.cloud.admin.support.AdminLookupService lookup;

    @InjectMocks
    private StoreAdminHandler storeHandler;

    private static StoreEntity store(Long id) {
        StoreEntity e = new StoreEntity();
        e.setId(id);
        return e;
    }

    @Test
    @DisplayName("门店有订单:拒绝删除")
    void store_rejectedWhenOrdered() {
        given(referenceMapper.countOrdersByStore(1L)).willReturn(66L);

        assertThatThrownBy(() -> storeHandler.beforeDelete(store(1L)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("66 笔订单")
                .hasMessageContaining("停用");
    }

    @Test
    @DisplayName("门店无订单但有签到 / 排队记录:仍然拒绝(到店核验是既成事实)")
    void store_rejectedWhenCheckedIn() {
        given(referenceMapper.countOrdersByStore(1L)).willReturn(0L);
        given(referenceMapper.countAppointmentsByStore(1L)).willReturn(0L);
        given(referenceMapper.countCheckinsByStore(1L)).willReturn(9L);

        assertThatThrownBy(() -> storeHandler.beforeDelete(store(1L)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("9 条到店签到");
    }

    @Test
    @DisplayName("门店级联清理:号源 + 购物车 + 套餐关联,且号源余量失效")
    void store_cascadesConfigData() {
        given(referenceMapper.selectScheduleIdsByStore(1L)).willReturn(List.of(201L));

        storeHandler.afterDelete(store(1L));

        verify(referenceMapper).deleteSchedulesByStore(1L);
        verify(referenceMapper).deleteCartsByStore(1L);
        verify(referenceMapper).deleteStorePackagesByStore(1L);
        verify(scheduleStockService).evictAfterCommit(201L);
    }

    /* ==================== 分类 ==================== */

    @InjectMocks
    private CategoryAdminHandler categoryHandler;

    private static CategoryEntity category(Long id) {
        CategoryEntity e = new CategoryEntity();
        e.setId(id);
        return e;
    }

    @Test
    @DisplayName("分类下还有套餐:拒绝删除(删了套餐的分类名会变空)")
    void category_rejectedWhenPackagesExist() {
        given(referenceMapper.countPackagesByCategory(3L)).willReturn(15L);

        assertThatThrownBy(() -> categoryHandler.beforeDelete(category(3L)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("15 个套餐");
    }

    @Test
    @DisplayName("空分类:允许删除")
    void category_emptyAllowed() {
        given(referenceMapper.countPackagesByCategory(3L)).willReturn(0L);

        categoryHandler.beforeDelete(category(3L));   // 不抛异常即通过
    }

    /* ==================== 优惠券 ==================== */

    @Mock
    private CouponMapper couponMapper;

    @InjectMocks
    private CouponAdminHandler couponHandler;

    private static CouponEntity coupon(Long id) {
        CouponEntity e = new CouponEntity();
        e.setId(id);
        return e;
    }

    @Test
    @DisplayName("券已被领取:拒绝删除(用户手里的券是资产)")
    void coupon_rejectedWhenClaimed() {
        given(referenceMapper.countCouponUsersByCoupon(1L)).willReturn(1L);

        assertThatThrownBy(() -> couponHandler.beforeDelete(coupon(1L)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("已被领取 1 张")
                .hasMessageContaining("停用");
    }

    @Test
    @DisplayName("券被订单使用过:拒绝删除")
    void coupon_rejectedWhenUsedByOrder() {
        given(referenceMapper.countCouponUsersByCoupon(1L)).willReturn(0L);
        given(referenceMapper.countOrdersByCoupon(1L)).willReturn(6L);

        assertThatThrownBy(() -> couponHandler.beforeDelete(coupon(1L)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("6 笔订单");
    }

    /* ==================== 号源 booked 保护 ==================== */

    @Mock
    private ScheduleMapper scheduleMapper;

    @InjectMocks
    private AdminScheduleHandler scheduleHandler;

    private static ScheduleEntity schedule(Long id, int capacity, int booked) {
        ScheduleEntity e = new ScheduleEntity();
        e.setId(id);
        e.setCapacity(capacity);
        e.setBooked(booked);
        e.setStatus(1);
        return e;
    }

    @Test
    @DisplayName("★ booked 不再从 DTO 收:前端传 0 也改不动已预约数")
    void schedule_ignoresBookedFromDto() {
        ScheduleEntity entity = schedule(463L, 20, 10);
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("capacity", "20");
        dto.put("booked", "0");        // 运营想把已约数清零,凭空造 20 个号

        scheduleHandler.fromDTO(dto, entity);

        // 实体是库里读出来的当前值,booked 必须原样保留 —— 收了这个字段就是超卖
        assertThat(entity.getBooked()).isEqualTo(10);
        assertThat(entity.getCapacity()).isEqualTo(20);
    }

    @Test
    @DisplayName("★ 调容量时以「实际有效预约数」为底线,booked 偏小也拦得住")
    void schedule_capacityFloorUsesRealAppointments() {
        // booked 被历史脏数据冲成 0,但实际有 2 个人约了
        given(referenceMapper.countActiveAppointmentsBySchedule(463L)).willReturn(2L);

        assertThatThrownBy(() -> scheduleHandler.beforeUpdate(schedule(463L, 1, 0), Map.of()))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("容量不能小于已预约数(2)");
    }

    @Test
    @DisplayName("调容量:booked 与实际预约数取大者")
    void schedule_capacityFloorUsesMax() {
        // booked=10 虚高,实际只有 2 —— 底线仍是 10,不能把已扣的号抹掉
        given(referenceMapper.countActiveAppointmentsBySchedule(463L)).willReturn(2L);

        assertThatThrownBy(() -> scheduleHandler.beforeUpdate(schedule(463L, 5, 10), Map.of()))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("容量不能小于已预约数(10)");
    }

    @Test
    @DisplayName("号源下还有有效预约:拒绝删除(号源是物理删,删了预约单就悬空)")
    void schedule_rejectedWhenAppointed() {
        given(referenceMapper.countActiveAppointmentsBySchedule(463L)).willReturn(2L);

        assertThatThrownBy(() -> scheduleHandler.beforeDelete(schedule(463L, 20, 2)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("已有 2 人预约");
    }

    @Test
    @DisplayName("无人预约的号源:允许删除")
    void schedule_emptyAllowed() {
        given(referenceMapper.countActiveAppointmentsBySchedule(463L)).willReturn(0L);

        scheduleHandler.beforeDelete(schedule(463L, 20, 0));   // 不抛异常即通过
    }

    @Test
    @DisplayName("新建号源仍然从 0 开始:booked 走默认值,不依赖前端传")
    void schedule_newStartsFromZero() {
        ScheduleEntity entity = new ScheduleEntity();
        scheduleHandler.applyDefaults(entity);

        assertThat(entity.getBooked()).isZero();
        assertThat(entity.getStatus()).isEqualTo(1);
        // 新建路径不查预约数
        verifyNoInteractions(referenceMapper);
    }
}
