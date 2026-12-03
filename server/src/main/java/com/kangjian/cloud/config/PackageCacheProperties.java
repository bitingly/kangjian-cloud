package com.kangjian.cloud.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 缓存配置(kj.cache.*)。
 *
 * <p>只有套餐详情走 Redis 缓存(读多写少、查询最重);列表有意不缓存,理由见
 * {@code PackageService#page} 上的注释。
 *
 * <p>yml 里写 pkg-detail-ttl-seconds,字段叫 pkgDetailTtlSeconds ——
 * Spring 的 relaxed binding 自动把 kebab-case 映射成 camelCase(参考 PayProperties)。
 * 三个值都给默认值,配置项缺失也能跑。
 */
@Data
@Component
@ConfigurationProperties(prefix = "kj.cache")
public class PackageCacheProperties {

    /** 详情缓存基础 TTL(秒),默认 30 分钟 */
    private Long pkgDetailTtlSeconds = 1800L;

    /**
     * 雪崩抖动的上限(秒),默认 300。
     * 实际 TTL = 基础 TTL + 随机 0~300 秒,避免同一批 key 同时失效。
     */
    private Long pkgDetailJitterSeconds = 300L;

    /** 空标记(防穿透)TTL(秒),默认 90,规范建议 60~120 */
    private Long pkgNullTtlSeconds = 90L;

    /** 实际生效的详情 TTL:没配 / 配错(<=0)时按 30 分钟 */
    public long detailTtlSeconds() {
        return pkgDetailTtlSeconds == null || pkgDetailTtlSeconds <= 0 ? 1800L : pkgDetailTtlSeconds;
    }

    /** 实际生效的抖动上限:没配 / 配错(<0)时按 300 秒 */
    public long detailJitterSeconds() {
        return pkgDetailJitterSeconds == null || pkgDetailJitterSeconds < 0 ? 300L : pkgDetailJitterSeconds;
    }

    /** 实际生效的空标记 TTL:没配 / 配错(<=0)时按 90 秒 */
    public long nullMarkerTtlSeconds() {
        return pkgNullTtlSeconds == null || pkgNullTtlSeconds <= 0 ? 90L : pkgNullTtlSeconds;
    }
}
