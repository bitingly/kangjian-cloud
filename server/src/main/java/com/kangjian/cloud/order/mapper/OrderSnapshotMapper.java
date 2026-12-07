package com.kangjian.cloud.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.order.entity.OrderSnapshotEntity;

/**
 * 订单快照。
 *
 * <p>只写不读:目前没有"查看快照"的接口,快照的用途是事后排查与对账
 * (直接查库或接审计导出)。真要开放给管理端时,在这个 Mapper 上加一个按 order_id 的查询即可。
 */
public interface OrderSnapshotMapper extends BaseMapper<OrderSnapshotEntity> {
}
