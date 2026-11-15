package com.kangjian.cloud.product.service;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.common.result.RPage;
import com.kangjian.cloud.product.entity.CategoryEntity;
import com.kangjian.cloud.product.entity.PackageEntity;
import com.kangjian.cloud.product.mapper.CategoryMapper;
import com.kangjian.cloud.product.mapper.PackageMapper;
import com.kangjian.cloud.product.vo.PackageVo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** 套餐业务(只管套餐,分类业务见 CategoryService) */
@Service
@RequiredArgsConstructor
public class PackageService {

    private final CategoryMapper categoryMapper;
    private final PackageMapper packageMapper;
    private final CategoryService categoryService;

    /** 套餐列表(分页 + 关键字 + 排序) */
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

        Map<Long, String> categoryNames = categoryService.idNameMap();
        List<PackageVo> list = p.getRecords().stream()
                .map(e -> toVO(e, categoryNames.get(e.getCategoryId())))
                .toList();

        return RPage.of(p.getTotal(), list);
    }
    public PackageVo detail(Long id) {
        // ② 查一条
        PackageEntity e = packageMapper.selectById(id);

        // ③ 查不到 / 已下架 → 抛业务异常(全局处理器会转成 {code:400,msg:...})
        if (e == null || e.getStatus() == null || e.getStatus() != 1) {
            throw new BizException("套餐不存在或已下架");
        }

        // ④ 查分类名
        CategoryEntity category = categoryMapper.selectById(e.getCategoryId());
        String categoryName = category == null ? null : category.getName();

        // ⑤ 复用已有的 toVO(注意它是两个参数的)
        return toVO(e, categoryName);
    }

    /** 实体 → VO:字段改名在这里做 */
    private PackageVo toVO(PackageEntity e, String categoryName) {
        PackageVo vo = new PackageVo();
        vo.setId(e.getId());
        vo.setName(e.getName());
        vo.setSubtitle(e.getSubtitle());
        vo.setCategory(categoryName);
        vo.setCategoryId(e.getCategoryId());
        vo.setPrice(e.getPrice());
        vo.setOriginPrice(e.getOriginalPrice());
        vo.setCover(e.getCoverUrl());
        vo.setTags(e.getTags() == null || e.getTags().isBlank()
                ? List.of()
                : Arrays.stream(e.getTags().split(",")).map(String::trim).toList());
        vo.setDesc(e.getDescription());
        vo.setSales(e.getSales());
        vo.setStatus(e.getStatus());
        return vo;
    }
}