package com.kangjian.cloud.admin.handler;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.support.AdminCrudHandler;
import com.kangjian.cloud.product.category.entity.CategoryEntity;
import com.kangjian.cloud.product.category.mapper.CategoryMapper;
import com.kangjian.cloud.product.pkg.entity.PackageEntity;
import com.kangjian.cloud.product.pkg.mapper.PackageMapper;
import com.kangjian.cloud.product.pkg.vo.PackageCountVo;
import com.kangjian.cloud.product.pkg.vo.PackageItemVo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * domain = package → pms_package。
 *
 * <p>前端列名和实体字段不一致:category 是分类名(库里存 category_id)、
 * originPrice 对应 original_price、desc 对应 description。
 * groupCount / itemCount 来自 pms_package_group × pms_item 的统计,
 * 检查项明细只在详情(单条)时带上,列表不做 N+1。
 */
@Component
@RequiredArgsConstructor
public class AdminPackageHandler extends AdminCrudHandler<PackageEntity> {

    private static final Map<String, Integer> STATUS = dict("上线", 1, "下线", 0);
    private static final Map<Integer, String> STATUS_TEXT = invert(STATUS);

    private final PackageMapper packageMapper;
    private final CategoryMapper categoryMapper;

    @Override
    public String domain() {
        return "package";
    }

    @Override
    protected String label() {
        return "套餐";
    }

    @Override
    protected BaseMapper<PackageEntity> mapper() {
        return packageMapper;
    }

    @Override
    protected PackageEntity newEntity() {
        return new PackageEntity();
    }

    @Override
    protected Long idOf(PackageEntity entity) {
        return entity.getId();
    }

    @Override
    protected Map<String, Object> toVO(PackageEntity e) {
        Map<String, Object> r = row();
        r.put("id", e.getId());
        r.put("name", e.getName());
        r.put("category", null);
        r.put("price", e.getPrice());
        r.put("originPrice", e.getOriginalPrice());
        r.put("desc", e.getDescription());
        r.put("sales", e.getSales());
        r.put("groupCount", 0);
        r.put("itemCount", 0);
        r.put("status", labelOf(STATUS_TEXT, e.getStatus()));
        r.put("updatedAt", fmt(e.getUpdateTime()));
        r.put("groups", Collections.emptyList());
        return r;
    }

    @Override
    protected void fillComputed(List<PackageEntity> entities, List<Map<String, Object>> rows) {
        if (entities.isEmpty()) {
            return;
        }
        Set<Long> categoryIds = new HashSet<>();
        for (PackageEntity e : entities) {
            if (e.getCategoryId() != null) {
                categoryIds.add(e.getCategoryId());
            }
        }
        Map<Long, String> categoryNames = categoryIds.isEmpty() ? Collections.emptyMap()
                : categoryMapper.selectBatchIds(categoryIds).stream()
                .collect(Collectors.toMap(CategoryEntity::getId, CategoryEntity::getName, (a, b) -> a));

        List<Long> ids = entities.stream().map(PackageEntity::getId).filter(Objects::nonNull).toList();
        Map<Long, PackageCountVo> counts = ids.isEmpty() ? Collections.emptyMap()
                : packageMapper.selectCountsByPackageIds(ids).stream()
                .collect(Collectors.toMap(PackageCountVo::getPackageId, c -> c, (a, b) -> a));

        // 详情(单条)才拼检查项结构,列表只给组数/项数
        boolean single = entities.size() == 1;
        for (int i = 0; i < entities.size(); i++) {
            PackageEntity e = entities.get(i);
            Map<String, Object> r = rows.get(i);
            r.put("category", categoryNames.get(e.getCategoryId()));
            PackageCountVo c = counts.get(e.getId());
            r.put("groupCount", c == null || c.getGroupCount() == null ? 0 : c.getGroupCount());
            r.put("itemCount", c == null || c.getItemCount() == null ? 0 : c.getItemCount());
            if (single) {
                r.put("groups", groupsOf(e.getId()));
            }
        }
    }

    @Override
    protected void applyDefaults(PackageEntity entity) {
        entity.setSales(0);
        entity.setStatus(1);
    }

    @Override
    protected void fromDTO(Map<String, Object> dto, PackageEntity entity) {
        String name = text(dto, "name");
        if (name != null) {
            entity.setName(name);
        }
        String category = text(dto, "category");
        if (category != null) {
            entity.setCategoryId(resolveCategoryId(category));
        }
        java.math.BigDecimal price = decimalOf(dto, "price");
        if (price != null) {
            entity.setPrice(price);
        }
        java.math.BigDecimal originPrice = decimalOf(dto, "originPrice");
        if (originPrice != null) {
            entity.setOriginalPrice(originPrice);
        }
        String desc = text(dto, "desc");
        if (desc != null) {
            entity.setDescription(desc);
        }
        String status = text(dto, "status");
        if (status != null && !status.isEmpty()) {
            entity.setStatus(codeOf(STATUS, status, "状态"));
        }
    }

    @Override
    protected List<String> keywordColumns() {
        return List.of("name");
    }

    @Override
    protected Integer statusCode(String chinese) {
        return statusOf(STATUS, chinese);
    }

    private Long resolveCategoryId(String name) {
        CategoryEntity category = categoryMapper.selectOne(new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<CategoryEntity>()
                .eq("name", name).last("LIMIT 1"));
        // 分类名允许不存在时忽略,不阻塞套餐保存
        return category == null ? null : category.getId();
    }

    private List<Map<String, Object>> groupsOf(Long packageId) {
        List<PackageItemVo> items = packageMapper.selectItemsByPackageId(packageId);
        Map<String, List<Map<String, Object>>> grouped = new LinkedHashMap<>();
        for (PackageItemVo item : items) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("name", item.getItemName());
            row.put("note", item.getRefRange());
            grouped.computeIfAbsent(item.getGroupName(), k -> new ArrayList<>()).add(row);
        }
        List<Map<String, Object>> groups = new ArrayList<>(grouped.size());
        grouped.forEach((name, list) -> {
            Map<String, Object> g = new LinkedHashMap<>();
            g.put("name", name);
            g.put("items", list);
            groups.add(g);
        });
        return groups;
    }
}
