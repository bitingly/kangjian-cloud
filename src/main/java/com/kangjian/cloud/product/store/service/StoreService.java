package com.kangjian.cloud.product.store.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.kangjian.cloud.product.store.entity.StoreEntity;
import com.kangjian.cloud.product.store.mapper.StoreMapper;
import com.kangjian.cloud.product.store.vo.StoreVo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 门店业务。
 * 只做一件事:把 pms_store 查出来,转成前端要的形状(StoreVo)。
 */
@Service
@RequiredArgsConstructor
public class StoreService {

    private final StoreMapper storeMapper;

    /**
     * 门店列表(只返回营业中的门店)。
     * ★ pms_store 没有 sort 列,所以按 id 升序;想按自定义顺序排,得先给表加列。
     */
    public List<StoreVo> list() {
        return storeMapper.selectList(
                        Wrappers.<StoreEntity>lambdaQuery()
                                .eq(StoreEntity::getStatus, 1)
                                .orderByAsc(StoreEntity::getId))
                .stream()
                .map(this::toVO)
                .toList();
    }

    /**
     * 实体 → VO。
     * 只保留前端真正要的 5 个字段:
     *   deptId / longitude / latitude / status / deleted / createTime / updateTime 都不对外。
     */
    private StoreVo toVO(StoreEntity e) {
        StoreVo vo = new StoreVo();
        vo.setId(e.getId());
        vo.setName(e.getName());
        vo.setAddress(e.getAddress());
        vo.setPhone(e.getPhone());
        vo.setBusinessHours(e.getBusinessHours());
        return vo;
    }
}
