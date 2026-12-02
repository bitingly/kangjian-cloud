package com.kangjian.cloud.admin.handler;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.entity.DictDataEntity;
import com.kangjian.cloud.admin.entity.DictTypeEntity;
import com.kangjian.cloud.admin.mapper.DictDataMapper;
import com.kangjian.cloud.admin.mapper.DictTypeMapper;
import com.kangjian.cloud.admin.support.AdminCrudHandler;
import com.kangjian.cloud.admin.support.AdminLookupService;
import com.kangjian.cloud.common.exception.BizException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * domain = dict → sys_dict_type(字典类型)。
 * 前端列:id / dictType / dictName / dataCount / status / updatedAt
 *
 * <p>计算字段:dataCount = sys_dict_data 里同 dict_type 的条数(一次 GROUP BY)。
 * 删除字典类型时,把它下面的字典项一起逻辑删除(sys_dict_data 也有 deleted 列),
 * 否则会留下永远查不到的孤儿字典项。
 */
@Component
@RequiredArgsConstructor
public class DictAdminHandler extends AdminCrudHandler<DictTypeEntity> {

    /** sys_dict_type.status:1 启用 / 0 停用 */
    private static final Map<String, Integer> STATUS = dict("启用", 1, "停用", 0);
    private static final Map<Integer, String> STATUS_TEXT = invert(STATUS);

    private final DictTypeMapper dictTypeMapper;
    private final DictDataMapper dictDataMapper;
    private final AdminLookupService lookup;

    @Override
    public String domain() {
        return "dict";
    }

    @Override
    protected String label() {
        return "字典";
    }

    @Override
    protected BaseMapper<DictTypeEntity> mapper() {
        return dictTypeMapper;
    }

    @Override
    protected DictTypeEntity newEntity() {
        return new DictTypeEntity();
    }

    @Override
    protected Long idOf(DictTypeEntity entity) {
        return entity.getId();
    }

    @Override
    protected List<String> keywordColumns() {
        // 前端 placeholder:字典类型 / 名称
        return List.of("dict_type", "dict_name");
    }

    @Override
    protected Integer statusCode(String chinese) {
        return statusOf(STATUS, chinese);
    }

    @Override
    protected void applyDefaults(DictTypeEntity entity) {
        entity.setStatus(1);
    }

    @Override
    protected Map<String, Object> toVO(DictTypeEntity entity) {
        Map<String, Object> row = row();
        row.put("id", entity.getId());
        row.put("dictType", entity.getDictType());
        row.put("dictName", entity.getDictName());
        row.put("dataCount", 0);        // fillComputed 里补
        row.put("status", labelOf(STATUS_TEXT, entity.getStatus()));
        row.put("updatedAt", fmt(entity.getUpdateTime()));
        return row;
    }

    @Override
    protected void fromDTO(Map<String, Object> dto, DictTypeEntity entity) {
        String dictType = text(dto, "dictType");
        if (dictType != null) {
            if (!StringUtils.hasText(dictType)) {
                throw new BizException("字典类型不能为空");
            }
            entity.setDictType(dictType);
        }
        String dictName = text(dto, "dictName");
        if (dictName != null) {
            if (!StringUtils.hasText(dictName)) {
                throw new BizException("字典名称不能为空");
            }
            entity.setDictName(dictName);
        }
        Integer status = statusCode(text(dto, "status"));
        if (status != null) {
            entity.setStatus(status);
        }
    }

    @Override
    protected void beforeInsert(DictTypeEntity entity, Map<String, Object> dto) {
        if (!StringUtils.hasText(entity.getDictType())) {
            throw new BizException("字典类型不能为空");
        }
        if (!StringUtils.hasText(entity.getDictName())) {
            throw new BizException("字典名称不能为空");
        }
    }

    @Override
    protected void beforeDelete(DictTypeEntity entity) {
        if (!StringUtils.hasText(entity.getDictType())) {
            return;
        }
        // sys_dict_data 有 @TableLogic → 这里会把该类型下的字典项一起置 deleted = 1
        dictDataMapper.delete(new QueryWrapper<DictDataEntity>().eq("dict_type", entity.getDictType()));
    }

    @Override
    protected void fillComputed(List<DictTypeEntity> entities, List<Map<String, Object>> rows) {
        if (entities.isEmpty()) {
            return;
        }
        List<String> types = entities.stream()
                .map(DictTypeEntity::getDictType)
                .filter(Objects::nonNull)
                .toList();
        Map<String, Long> counts = lookup.dictDataCount(types);
        for (int i = 0; i < entities.size(); i++) {
            String type = entities.get(i).getDictType();
            rows.get(i).put("dataCount", type == null ? 0L : counts.getOrDefault(type, 0L));
        }
    }
}
