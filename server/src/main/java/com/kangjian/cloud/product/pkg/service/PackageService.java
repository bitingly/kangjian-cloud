package com.kangjian.cloud.product.pkg.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.kangjian.cloud.common.result.RPage;
import com.kangjian.cloud.product.category.service.CategoryService;
import com.kangjian.cloud.product.pkg.cache.PackageCacheService;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.pkg.vo.PackageCountVo;
import com.kangjian.cloud.product.pkg.vo.PackageVo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 套餐业务(只管套餐,分类业务见 CategoryService)。
 *
 * <p>缓存边界:<b>详情缓存、列表不缓存</b>。详情走 {@link PackageCacheService}(读写都在那边),
 * 列表直接查库,理由见 {@link #page}。
 */
@Service
@RequiredArgsConstructor
public class PackageService {

    private final PackageMapper packageMapper;
    private final CategoryService categoryService;
    private final PackageCacheService packageCacheService;
    /**
     * 列表卡片的「X 组 / Y 项」统一从这里取:无例外走聚合 SQL,有例外按合并后口径算,
     * 保证与详情页({@link PackageCacheService#getDetail})永远一致。
     * 依赖方向 service → resolver → assembler → mapper,不会绕成环。
     */
    private final PackageCountResolver packageCountResolver;

    /**
     * 套餐列表(分页 + 关键字 + 排序)。这里有意不做缓存。
     *
     * <p>维度太多:page × size × categoryId × keyword × 4 种排序 = 组合爆炸,
     * key 数量远大于真实套餐数,命中率却很低;而且改任意一个套餐,
     * 理论上要让所有可能包含它的分页 key 失效,排序和分页又会让旧 key 位置全变。
     * 收益也有限:列表有分页和索引,单次耗时远低于详情那条两跳 JOIN。
     *
     * <p>真到了扛不住那天,先缓存"分类名映射"这类稳定字典,或上 Redis 分页游标,
     * 而不是给这个组合爆炸的查询硬套一层缓存。
     */
    public RPage<PackageVo> page(int page, int size, Long categoryId, String keyword, String sortBy) {

        var wrapper = Wrappers.<PackageEntity>lambdaQuery()
                .eq(PackageEntity::getStatus, 1)
                .eq(categoryId != null, PackageEntity::getCategoryId, categoryId)
                .and(StringUtils.hasText(keyword), w -> w
                        .like(PackageEntity::getName, keyword)
                        .or().like(PackageEntity::getSubtitle, keyword));

        // 未识别的排序参数按 sort 升序 + id 降序兜底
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
                .map(e -> PackageVo.from(e, categoryNames.get(e.getCategoryId())))
                .toList();

        // 列表卡片要显示"X 个检查组 · Y 个检查项",这两个字段原来只有详情接口填
        fillCounts(list);

        return RPage.of(p.getTotal(), list);
    }

    /**
     * 批量回填检查组数 / 检查项数。
     *
     * <p>走 {@link PackageCountResolver#resolve}:无项级例外时它内部就是原来那条聚合 SQL
     * (列表热路径不变);有例外时它按 assembler 合并后的列表统计,与详情页同口径 ——
     * 否则同一套餐会出现"卡片 2 组 6 项、详情 3 组 7 项"。
     */
    private void fillCounts(List<PackageVo> list) {
        if (list.isEmpty()) return;
        List<Long> ids = list.stream().map(PackageVo::getId).filter(Objects::nonNull).toList();
        Map<Long, PackageCountVo> counts = packageCountResolver.resolve(ids);
        for (PackageVo vo : list) {
            PackageCountVo c = counts.get(vo.getId());
            if (c != null) {
                vo.setGroupCount(c.getGroupCount());
                vo.setItemCount(c.getItemCount());
            }
        }
    }

    /**
     * 套餐详情:走缓存(read-through)。
     * 回源的 SQL 放在缓存类而不是本类,是为了避免 Service ↔ Cache 循环依赖。
     */
    public PackageVo detail(Long id) {
        return packageCacheService.getDetail(id);
    }
}
