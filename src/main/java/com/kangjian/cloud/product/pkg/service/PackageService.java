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
import com.kangjian.cloud.product.pkg.vo.PackageCountVo;
import com.kangjian.cloud.product.pkg.vo.PackageGroupVo;
import com.kangjian.cloud.product.pkg.vo.PackageItemVo;
import com.kangjian.cloud.product.pkg.vo.PackageVo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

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

        // ★ 列表页卡片要显示"X 个检查组 · Y 个检查项":批量统计后回填(groupCount/itemCount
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
        List<PackageItemVo> items = packageMapper.selectItemsByPackageId(id);
        vo.setItems(items);

        // ★ 前端详情页要"套餐 → 检查组 → 检查项"三层结构,这里按 groupName 分组
        //   LinkedHashMap 保证分组顺序 = SQL 里 ORDER BY g.sort 的顺序
        Map<String, List<PackageItemVo>> grouped = new LinkedHashMap<>();
        for (PackageItemVo item : items) {
            // 检查组名为空时兜底成"其他",避免前端渲染出没有标题的折叠面板
            String groupName = StringUtils.hasText(item.getGroupName()) ? item.getGroupName() : "其他";
            grouped.computeIfAbsent(groupName, k -> new ArrayList<>()).add(item);
        }
        List<PackageGroupVo> groups = new ArrayList<>(grouped.size());
        grouped.forEach((name, groupItems) -> groups.add(new PackageGroupVo(name, groupItems)));
        vo.setGroups(groups);
        vo.setGroupCount(groups.size());
        vo.setItemCount(items.size());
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
