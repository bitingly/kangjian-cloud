package com.kangjian.cloud.admin.handler;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.mapper.AdminReferenceMapper;
import com.kangjian.cloud.admin.support.AdminCrudHandler;
import com.kangjian.cloud.admin.support.AdminLookupService;
import com.kangjian.cloud.common.exception.BizException;
import com.kangjian.cloud.product.category.entity.CategoryEntity;
import com.kangjian.cloud.product.category.mapper.CategoryMapper;
import com.kangjian.cloud.product.pkg.cache.PackageCacheService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * domain = category → pms_category(套餐分类)。
 * 前端列:id / name / code / sort / packageCount / status
 * 计算字段:packageCount = 该分类下的套餐数(pms_package 一次 GROUP BY 批量算)。
 */
@Component
@RequiredArgsConstructor
public class CategoryAdminHandler extends AdminCrudHandler<CategoryEntity> {

    /** pms_category.status:1 上架(启用) / 0 下架(停用) */
    private static final Map<String, Integer> STATUS = dict("启用", 1, "停用", 0);
    private static final Map<Integer, String> STATUS_TEXT = invert(STATUS);

    private final CategoryMapper categoryMapper;
    private final AdminLookupService lookup;
    private final PackageCacheService packageCacheService;
    /** 删除前的跨表引用校验 */
    private final AdminReferenceMapper referenceMapper;

    @Override
    public String domain() {
        return "category";
    }

    @Override
    protected String label() {
        return "分类";
    }

    @Override
    protected BaseMapper<CategoryEntity> mapper() {
        return categoryMapper;
    }

    @Override
    protected CategoryEntity newEntity() {
        return new CategoryEntity();
    }

    @Override
    protected Long idOf(CategoryEntity entity) {
        return entity.getId();
    }

    @Override
    protected List<String> keywordColumns() {
        // 前端 placeholder:分类名称 / 编码
        return List.of("name", "code");
    }

    @Override
    protected Integer statusCode(String chinese) {
        return statusOf(STATUS, chinese);
    }

    @Override
    protected void applyDefaults(CategoryEntity entity) {
        entity.setParentId(0L);     // pms_category.parent_id NOT NULL,业务上只有一级分类
        entity.setSort(0);
        entity.setStatus(1);
    }

    @Override
    protected Map<String, Object> toVO(CategoryEntity entity) {
        Map<String, Object> row = row();
        row.put("id", entity.getId());
        row.put("name", entity.getName());
        row.put("code", entity.getCode());
        row.put("sort", entity.getSort());
        row.put("packageCount", 0);     // fillComputed 里覆盖成真值
        row.put("status", labelOf(STATUS_TEXT, entity.getStatus()));
        return row;
    }

    @Override
    protected void fromDTO(Map<String, Object> dto, CategoryEntity entity) {
        String name = text(dto, "name");
        if (name != null) {
            if (!StringUtils.hasText(name)) {
                throw new BizException("分类名称不能为空");
            }
            entity.setName(name);
        }
        String code = text(dto, "code");
        if (code != null) {
            entity.setCode(code);
        }
        Integer sort = intOf(dto, "sort");
        if (sort != null) {
            entity.setSort(sort);
        }
        Integer status = statusCode(text(dto, "status"));
        if (status != null) {
            entity.setStatus(status);
        }
        // icon / parentId 不在前端表单里 → 不收;parent_id / icon 保持默认值
    }

    @Override
    protected void beforeInsert(CategoryEntity entity, Map<String, Object> dto) {
        if (!StringUtils.hasText(entity.getName())) {
            throw new BizException("分类名称不能为空");
        }
    }

    /**
     * 分类改名 / 启停用后,所有套餐详情缓存都要作废。
     *
     * <p>套餐详情的缓存里带着「分类名」这一列,而分类是共享的:
     * 改一次分类名,影响的是一整批套餐的详情 —— 所以这里用批量失效(evictAll),
     * 而不是逐个 id 删(也删不过来)。
     * 分类的写操作很少(运营偶尔改名),SCAN 一遍的成本可以忽略。
     */
    @Override
    protected void afterUpdate(CategoryEntity entity, Map<String, Object> dto) {
        packageCacheService.evictAllAfterCommit();
    }

    /**
     * 删除前:分类下还有套餐就拒绝。
     *
     * <p>套餐详情 / 列表里的「分类名」是按 {@code category_id} 现查的,分类被删后那些套餐的
     * 分类名会变成空 —— 运营只是删一个空分类,却让一批套餐看起来没有分类。
     * 要删先把这些套餐改到别的分类下,或者把它们也下线。
     *
     * <p>这里没有「级联」可言:分类和套餐是「一対多」的归属关系,不是「整体与部分」。
     * 把一批套餐跟着分类一起删掉,等于替人决定了一批商品的去留。
     */
    @Override
    protected void beforeDelete(CategoryEntity entity) {
        long packages = referenceMapper.countPackagesByCategory(entity.getId());
        if (packages > 0) {
            throw new BizException("该分类下还有 " + packages + " 个套餐,不能删除;"
                    + "请先把这些套餐移到其他分类");
        }
    }

    /** 删掉分类后,原来那些套餐的详情里分类名会变空,同样要批量失效 */
    @Override
    protected void afterDelete(CategoryEntity entity) {
        packageCacheService.evictAllAfterCommit();
    }

    @Override
    protected void fillComputed(List<CategoryEntity> entities, List<Map<String, Object>> rows) {
        if (entities.isEmpty()) {
            return;
        }
        List<Long> ids = entities.stream().map(CategoryEntity::getId).filter(Objects::nonNull).toList();
        Map<Long, Long> counts = lookup.packageCountByCategory(ids);
        for (int i = 0; i < entities.size(); i++) {
            Long id = entities.get(i).getId();
            rows.get(i).put("packageCount", id == null ? 0 : counts.getOrDefault(id, 0L));
        }
    }
}
