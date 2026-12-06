package com.kangjian.cloud.config;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.redisson.config.SingleServerConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

import java.time.Duration;

/**
 * Redisson 客户端配置。
 *
 * <p>为什么自己建 Bean 而不是用 redisson-spring-boot-starter:
 * starter 会用自己的连接工厂替换掉 Spring Boot 的 Lettuce 配置,
 * application.yml 里配的 lettuce.pool.max-active 等参数就全部失效了。
 * 这里只借 Redisson 的锁能力,普通读写仍然走 StringRedisTemplate。
 *
 * <p>连接参数刻意和 spring.data.redis.* 对齐:同一个 Redis,两套客户端各管一摊。
 */
@Configuration
public class RedissonConfig {

    @Bean(destroyMethod = "shutdown")
    public RedissonClient redissonClient(
            @Value("${spring.data.redis.host:127.0.0.1}") String host,
            @Value("${spring.data.redis.port:6379}") int port,
            @Value("${spring.data.redis.database:0}") int database,
            @Value("${spring.data.redis.password:}") String password,
            @Value("${spring.data.redis.timeout:3000ms}") Duration timeout) {

        Config config = new Config();
        SingleServerConfig server = config.useSingleServer()
                .setAddress("redis://" + host + ":" + port)
                .setDatabase(database)
                // 单机部署:连接数不用给太大,和 lettuce 池保持一致即可
                .setConnectionMinimumIdleSize(2)
                .setConnectionPoolSize(8)
                // 命令超时:和 spring.data.redis.timeout 一致,避免两套客户端行为不一样
                .setTimeout((int) timeout.toMillis());

        if (StringUtils.hasText(password)) {
            server.setPassword(password);
        }
        return Redisson.create(config);
    }
}
