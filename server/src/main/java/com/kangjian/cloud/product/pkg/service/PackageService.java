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
import java.util.stream.Collectors;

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
     * 套餐列表(分页 + 关键字 + 排序)。
     *
     * <p><b>这里有意不做缓存</b>(面试时这是个可以展开的判断):
     * <ul>
     *   <li>维度太多:page × size × categoryId × keyword × 4 种排序 = 组合爆炸,
     *       key 数量远大于真实套餐数,命中率却很低(用户翻一页、换一个关键词就是一个新 key);</li>
     *   <li>失效范围说不清:新增/修改/删除任意一个套餐,理论上要让"所有可能包含它的分页 key"失效,
     *       而排序和分页会让旧 key 的位置全变 —— 与其靠猜,不如不缓存,省掉一整类一致性问题;</li>
     *   <li>收益有限:列表本身有分页(默认 12 条)+ 索引,单次耗时远低于详情那条两跳 JOIN,
     *       把缓存留给"读多、查询重、结果稳定"的详情更划算。</li>
     * </ul>
     * 真到了列表扛不住的那天,正确的做法是先缓存"分类名映射"这类稳定的字典数据,或者上 Redis 分页游标,
     * 而不是给这个组合爆炸的查询硬套一层缓存。
     */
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
        // 将实体转换为 VO，并补充对应的分类名称(映射逻辑在 PackageVo.from,与详情共用一份)
        List<PackageVo> list = p.getRecords().stream()
                .map(e -> PackageVo.from(e, categoryNames.get(e.getCategoryId())))
                .toList();

        // 列表页卡片要显示"X 个检查组 · Y 个检查项":批量统计后回填(groupCount/itemCount
        //   原来只有详情接口填,列表页拿到 null → 卡片那行字永远不显示)
        fillCounts(list);

        // 封装为统一的分页返回结构(总数 + 当前页列表)
        return RPage.of(p.getTotal(), list);
    }

    /** 给列表里的套餐批量回填检查组数 / 检查项数(一条 SQL,不 N+1) */
    private void fillCounts(List<PackageVo> list) {
        if (list.isEmpty()) return;
        List<Long> ids = list.stream().map(PackageVo::getId).toList();
        Map<Long, PackageCountVo> counts = packageMapper.selectCountsByPackageIds(ids).stream()
                .collect(Collectors.toMap(PackageCountVo::getPackageId, c -> c, (a, b) -> a));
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
     *
     * <p>改造前这里直接查库(套餐 + 分类 + 检查项两跳 JOIN),是 C 端最重的一次读;
     * 现在统一交给 {@link PackageCacheService}:命中直接返回,未命中互斥回源,
     * 查不到时写入空标记防穿透,Redis 不可用时自动降级为直查数据库。
     *
     * <p>回源的 SQL 放在缓存类里(而不是继续留在本类),是为了避免
     * "Service 调 Cache、Cache 又调 Service"的循环依赖 —— 依赖方向保持单向:
     * controller → service → cache → mapper。
     */
    public PackageVo detail(Long id) {
        return packageCacheService.getDetail(id);
    }
}
