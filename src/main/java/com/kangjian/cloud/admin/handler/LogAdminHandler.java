package com.kangjian.cloud.admin.handler;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.admin.entity.OperLogEntity;
import com.kangjian.cloud.admin.mapper.OperLogMapper;
import com.kangjian.cloud.admin.support.AdminCrudHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * domain = log → sys_oper_log(操作日志)。【只读】页面,新增 / 修改 / 删除一律 400。
 * 前端列:id / username / module / action / method / url / ip / costMs / status / createTime
 *
 * <p>列名与前端不一致的地方:title → module、oper_name → username、business_type → action、
 * request_method → method、request_uri → url。
 * status 前端是「成功 / 失败」,库里是 1 / 0。
 */
@Component
@RequiredArgsConstructor
public class LogAdminHandler extends AdminCrudHandler<OperLogEntity> {

    /** sys_oper_log.status:0 失败 / 1 成功 */
    private static final Map<String, Integer> STATUS = dict("成功", 1, "失败", 0);
    private static final Map<Integer, String> STATUS_TEXT = invert(STATUS);
    /** sys_oper_log.business_type:0其他 1新增 2修改 3删除 4查询(只展示,不参与过滤/写入) */
    private static final Map<Integer, String> ACTION_TEXT = textDict(0, "其他", 1, "新增", 2, "修改", 3, "删除", 4, "查询");

    private final OperLogMapper operLogMapper;

    @Override
    public String domain() {
        return "log";
    }

    @Override
    protected String label() {
        return "操作日志";
    }

    @Override
    protected BaseMapper<OperLogEntity> mapper() {
        return operLogMapper;
    }

    @Override
    protected OperLogEntity newEntity() {
        return new OperLogEntity();
    }

    @Override
    protected Long idOf(OperLogEntity entity) {
        return entity.getId();
    }

    @Override
    protected List<String> keywordColumns() {
        // 前端 placeholder:账号 / 模块 / 接口
        return List.of("oper_name", "title", "request_uri");
    }

    @Override
    protected Integer statusCode(String chinese) {
        return statusOf(STATUS, chinese);
    }

    @Override
    protected boolean readonly() {
        return true;
    }

    @Override
    protected Map<String, Object> toVO(OperLogEntity entity) {
        Map<String, Object> row = row();
        row.put("id", entity.getId());
        row.put("username", entity.getOperName());
        row.put("module", entity.getTitle());
        row.put("action", entity.getBusinessType() == null ? null : ACTION_TEXT.get(entity.getBusinessType()));
        row.put("method", entity.getRequestMethod());
        row.put("url", entity.getRequestUri());
        row.put("ip", entity.getIp());
        row.put("costMs", entity.getCostMs());
        row.put("status", labelOf(STATUS_TEXT, entity.getStatus()));
        row.put("createTime", fmt(entity.getCreateTime()));
        return row;
    }

    @Override
    protected void fromDTO(Map<String, Object> dto, OperLogEntity entity) {
        // 只读域,不会被调用
    }

    @Override
    protected void applyDefaults(OperLogEntity entity) {
        // 只读域,不会被调用
    }
}
