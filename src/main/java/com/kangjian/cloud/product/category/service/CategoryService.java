package com.kangjian.cloud.product.category.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.kangjian.cloud.product.category.entity.CategoryEntity;
import com.kangjian.cloud.product.category.mapper.CategoryMapper;
import com.kangjian.cloud.product.category.vo.CategoryVo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 分类业务。
 * 只有一级分类,所以返回扁平列表;parentId 保留在 VO 里,前端需要树时自己组装。
 */
@Service
@RequiredArgsConstructor
public class CategoryService {

    private final CategoryMapper categoryMapper;

    /** 分类列表(扁平,只查上架的,按 sort 升序) */
    public List<CategoryVo> listCategory() {
        return categoryMapper.selectList(
                        Wrappers.<CategoryEntity>lambdaQuery()
                                .eq(CategoryEntity::getStatus, 1)
                                .orderByAsc(CategoryEntity::getSort))
                .stream()
                .map(this::toVO)
                .toList();
    }

    /** 分类名列表(前端筛选下拉用) */
    public List<String> listNames() {
        return categoryMapper.selectList(
                        Wrappers.<CategoryEntity>lambdaQuery()
                                .eq(CategoryEntity::getStatus, 1)
                                .orderByAsc(CategoryEntity::getSort))
                .stream()
                .map(CategoryEntity::getName)
                .toList();
    }

    /** id → name 映射,给套餐列表关联分类名用(避免 N+1) */
    public Map<Long, String> idNameMap() {
        return categoryMapper.selectList(
                        Wrappers.<CategoryEntity>lambdaQuery()
                                .eq(CategoryEntity::getStatus, 1))
                .stream()
                .collect(Collectors.toMap(CategoryEntity::getId, CategoryEntity::getName, (a, b) -> a));
    }

    private CategoryVo toVO(CategoryEntity e) {
        CategoryVo vo = new CategoryVo();
        vo.setId(e.getId());
        vo.setParentId(e.getParentId());
        vo.setName(e.getName());
        vo.setSort(e.getSort());
        vo.setIcon(e.getIcon());
        vo.setStatus(e.getStatus());
        return vo;
    }
}