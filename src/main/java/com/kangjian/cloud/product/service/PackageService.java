package com.kangjian.cloud.product.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.kangjian.cloud.common.result.RPage;
import com.kangjian.cloud.product.entity.PackageEntity;
import com.kangjian.cloud.product.mapper.PackageMapper;
import com.kangjian.cloud.product.vo.PackageVo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Arrays;
import java.util.List;

@Service
@RequiredArgsConstructor
public class PackageService {

    private final PackageMapper packageMapper;

    /** 套餐列表(分页 + 关键字 + 排序),返回前端要的 { total, list } */
    public RPage<PackageVo> page(int page, int size, String keyword, String sortBy) {

        var wrapper = Wrappers.<PackageEntity>lambdaQuery()
                .eq(PackageEntity::getStatus, 1)
                .and(StringUtils.hasText(keyword), w -> w
                        .like(PackageEntity::getName, keyword)
                        .or().like(PackageEntity::getSubtitle, keyword));

        if ("priceAsc".equals(sortBy)) {
            wrapper.orderByAsc(PackageEntity::getPrice);
        } else if ("priceDesc".equals(sortBy)) {
            wrapper.orderByDesc(PackageEntity::getPrice);
        } else if ("salesDesc".equals(sortBy)) {
            wrapper.orderByDesc(PackageEntity::getSales);
        } else {
            wrapper.orderByAsc(PackageEntity::getSort).orderByDesc(PackageEntity::getId);
        }

        IPage<PackageEntity> p = packageMapper.selectPage(new Page<>(page, size), wrapper);

        List<PackageVo> list = p.getRecords().stream().map(this::toVO).toList();

        return RPage.of(p.getTotal(), list);
    }

    /** 实体 → VO:字段改名在这里做 */
    private PackageVo toVO(PackageEntity e) {
        PackageVo vo = new PackageVo();
        vo.setId(e.getId());
        vo.setName(e.getName());
        vo.setSubtitle(e.getSubtitle());
        vo.setCategoryId(e.getCategoryId());
        vo.setPrice(e.getPrice());
        vo.setOriginPrice(e.getOriginalPrice());     // 改名 1
        vo.setCover(e.getCoverUrl());                // 改名 2
        vo.setDesc(e.getDescription());              // 改名 3
        vo.setTags(e.getTags() == null || e.getTags().isBlank()
                ? List.of()
                : Arrays.stream(e.getTags().split(",")).map(String::trim).toList());   // 逗号串 → 数组
        vo.setSales(e.getSales());
        vo.setStatus(e.getStatus());
        return vo;
    }
}
