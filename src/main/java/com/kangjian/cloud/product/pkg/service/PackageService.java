package com.kangjian.cloud.product.pkg.service;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.common.result.RPage;
import com.kangjian.cloud.product.category.entity.CategoryEntity;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.category.mapper.CategoryMapper;
import com.kangjian.cloud.product.category.service.CategoryService;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.pkg.vo.PackageVo;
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
    public RPage<PackageVo> page(int page, int size, Long categoryId, String keyword, String sortBy) {

        // 组装查询条件：仅查询上架(status=1)的套餐，若关键字非空则按名称或副标题模糊匹配
        var wrapper = Wrappers.<PackageEntity>lambdaQuery()
                .eq(PackageEntity::getStatus, 1)
                .eq(categoryId != null, PackageEntity::getCategoryId, categoryId)
                .and(StringUtils.hasText(keyword), w -> w
                        .like(PackageEntity::getName, keyword)
                        .or().like(PackageEntity::getSubtitle, keyword));

        // 根据排序字段选择排序方式；未识别到合法排序参数时，按 sort 升序、id 降序兜底
        if ("priceAsc".equals(sortBy)) {
            wrapper.orderByAsc(PackageEntity::getPrice);          // 价格升序
        } else if ("priceDesc".equals(sortBy)) {
            wrapper.orderByDesc(PackageEntity::getPrice);         // 价格降序
        } else if ("salesDesc".equals(sortBy)) {
            wrapper.orderByDesc(PackageEntity::getSales);         // 销量降序
        } else {
            wrapper.orderByAsc(PackageEntity::getSort).orderByDesc(PackageEntity::getId); // 默认：权重升序 + 最新优先
        }

        // 执行分页查询，返回当前页数据与总记录数
        IPage<PackageEntity> p = packageMapper.selectPage(new Page<>(page, size), wrapper);

        // 批量获取分类名映射，避免每条记录重复查询分类
        Map<Long, String> categoryNames = categoryService.idNameMap();
        // 将实体转换为 VO，并补充对应的分类名称
        List<PackageVo> list = p.getRecords().stream()
                .map(e -> toVO(e, categoryNames.get(e.getCategoryId())))
                .toList();

        // 封装为统一的分页返回结构(总数 + 当前页列表)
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
        PackageVo vo = toVO(e, categoryName);
        // ★ 详情才查检查项(列表不查,否则每条套餐都要多打一次两表 JOIN)
        vo.setItems(packageMapper.selectItemsByPackageId(id));
        return vo;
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
