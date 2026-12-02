package com.kangjian.cloud.admin.handler;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.entity.AuditLogEntity;
import com.kangjian.cloud.admin.mapper.AuditLogMapper;
import com.kangjian.cloud.admin.support.AdminCrudHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * domain = audit → sys_audit_log(字段级变更审计)。【只读】页面。
 * 前端列:id / tableName / bizId / fieldName / oldValue / newValue / operName / operTime
 *
 * <p>这张表没有 status 列,前端也没有状态下拉 → statusCode 恒返回 null,不做状态过滤。
 */
@Component
@RequiredArgsConstructor
public class AuditLogAdminHandler extends AdminCrudHandler<AuditLogEntity> {

    private final AuditLogMapper auditLogMapper;

    @Override
    public String domain() {
        return "audit";
    }

    @Override
    protected String label() {
        return "审计日志";
    }

    @Override
    protected BaseMapper<AuditLogEntity> mapper() {
        return auditLogMapper;
    }

    @Override
    protected AuditLogEntity newEntity() {
        return new AuditLogEntity();
    }

    @Override
    protected Long idOf(AuditLogEntity entity) {
        return entity.getId();
    }

    @Override
    protected List<String> keywordColumns() {
        // 前端 placeholder:表名 / 字段 / 操作人
        return List.of("table_name", "field_name", "oper_name");
    }

    @Override
    protected Integer statusCode(String chinese) {
        return null;    // 没有 status 列
    }

    @Override
    protected boolean readonly() {
        return true;
    }

    @Override
    protected Map<String, Object> toVO(AuditLogEntity entity) {
        Map<String, Object> row = row();
        row.put("id", entity.getId());
        row.put("tableName", entity.getTableName());
        row.put("bizId", entity.getBizId());
        row.put("fieldName", entity.getFieldName());
        row.put("oldValue", entity.getOldValue());
        row.put("newValue", entity.getNewValue());
        row.put("operName", entity.getOperName());
        row.put("operTime", fmt(entity.getOperTime()));
        return row;
    }

    @Override
    protected void fromDTO(Map<String, Object> dto, AuditLogEntity entity) {
        // 只读域,不会被调用
    }

    @Override
    protected void applyDefaults(AuditLogEntity entity) {
        // 只读域,不会被调用
    }
}
