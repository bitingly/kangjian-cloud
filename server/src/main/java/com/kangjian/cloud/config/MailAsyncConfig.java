package com.kangjian.cloud.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 异步任务线程池配置。
 * ★ @EnableAsync 放这里(而不是启动类),和线程池定义放在一起更内聚。
 */
@Configuration
@EnableAsync
public class MailAsyncConfig {

    @Bean("mailExecutor")
    public Executor mailExecutor() {
        ThreadPoolTaskExecutor ex = new ThreadPoolTaskExecutor();
        ex.setCorePoolSize(2);                    // 常驻线程
        ex.setMaxPoolSize(5);                     // 峰值线程
        ex.setQueueCapacity(200);                 // 队列长度
        ex.setKeepAliveSeconds(60);               // 空闲线程存活秒数
        ex.setThreadNamePrefix("mail-");          // ★ 日志里能认出来
        // ★ 队列满了不抛异常,降级为调用方线程执行(至少不丢任务)
        ex.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        // initialize() 不用手动调:ThreadPoolTaskExecutor 实现了 InitializingBean,
        // 作为 @Bean 返回后 Spring 会自动调 afterPropertiesSet() -> initialize()
        return ex;
    }
}