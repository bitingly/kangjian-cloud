package com.kangjian.cloud.admin.log;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.kangjian.cloud.admin.log.mapper.OperLogMapper;
import com.kangjian.cloud.common.result.RPage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * 操作日志的写入与查询。
 *
 * <p><b>写入必须"绝不影响业务":</b>日志表写失败(锁超时、磁盘满、字段超长)
 * 不能让一次正常的套餐修改变成 500。所以 {@link #record} 自己吞掉所有异常,
 * 只在应用日志里留一条 error 供巡检。
 *
 * <p><b>为什么是 REQUIRES_NEW:</b> 这条记录要独立于业务事务。
 * 业务回滚时"某人尝试删除套餐但失败了"这条事实仍然有价值,必须留下来;
 * 如果共用事务,回滚会把日志一起干掉,恰好抹掉了最需要看的那次失败。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OperLogService {

    private static final int DEFAULT_SIZE = 20;
    private static final int MAX_SIZE = 200;

    private final OperLogMapper operLogMapper;

    /**
     * 落一条日志。任何异常都吞掉。
     *
     * @return 是否写成功(仅单测与巡检用,业务侧不看返回值)
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public boolean record(OperLogEntity entity) {
        try {
            operLogMapper.insert(entity);
            return true;
        } catch (Exception e) {
            // 降级:至少让应用日志里能看到"这条操作没进审计表",避免静默丢失
            log.error("[操作日志] 写入失败 title={} uri={} oper={} err={}",
                    entity.getTitle(), entity.getRequestUri(), entity.getOperId(), e.getMessage());
            return false;
        }
    }

    /** 分页查询:按标题 / 操作人 / 路径模糊匹配,可按成功失败过滤 */
    public RPage<OperLogVO> page(Integer page, Integer size, String keyword, Integer status) {
        int current = (page == null || page < 1) ? 1 : page;
        int limit = (size == null || size < 1) ? DEFAULT_SIZE : Math.min(size, MAX_SIZE);

        LambdaQueryWrapper<OperLogEntity> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like(OperLogEntity::getTitle, kw)
                    .or().like(OperLogEntity::getOperName, kw)
                    .or().like(OperLogEntity::getRequestUri, kw));
        }
        if (status != null) {
            wrapper.eq(OperLogEntity::getStatus, status);
        }
        // 日志永远按"最近发生的"排;id 兜底,同一秒内的多条也有稳定顺序
        wrapper.orderByDesc(OperLogEntity::getCreateTime).orderByDesc(OperLogEntity::getId);

        Page<OperLogEntity> mpPage = new Page<>(current, limit);
        Page<OperLogEntity> result = operLogMapper.selectPage(mpPage, wrapper);

        List<OperLogVO> rows = result.getRecords().stream().map(OperLogVO::of).toList();
        return RPage.of(result.getTotal(), rows);
    }
}
