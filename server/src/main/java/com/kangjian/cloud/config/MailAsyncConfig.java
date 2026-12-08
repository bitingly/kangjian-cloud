package com.kangjian.cloud.config;

import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskDecorator;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 异步任务线程池配置。
 * @EnableAsync 放这里(而不是启动类),和线程池定义放在一起更内聚。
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
        ex.setThreadNamePrefix("mail-");          // 日志里能认出来
        // 队列满了不抛异常,降级为调用方线程执行(至少不丢任务)
        ex.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        // 把主线程的 MDC(traceId)带到异步线程,否则 @Async 里打的日志全部没有 traceId
        ex.setTaskDecorator(new MdcTaskDecorator());
        // initialize() 不用手动调:ThreadPoolTaskExecutor 实现了 InitializingBean,
        // 作为 @Bean 返回后 Spring 会自动调 afterPropertiesSet() -> initialize()
        return ex;
    }

    /**
     * MDC 跨线程传递。
     *
     * <p>MDC 底层是 ThreadLocal:线程一换,上下文就没了。
     * @Async 提交给线程池执行时,异步线程拿到的是一份空的 MDC,
     * 于是"发验证码邮件"这段日志和触发它的那次请求断了联系。
     *
     * <p>做法是提交任务前拍一份快照,任务真正执行时再塞回去;
     * 执行完必须还原成异步线程原本的 MDC —— 线程池的线程是复用的,
     * 不还原就会把上一个任务的 traceId 带给下一个任务,比没有 traceId 更难查。
     */
    static class MdcTaskDecorator implements TaskDecorator {
        @Override
        public Runnable decorate(Runnable runnable) {
            Map<String, String> snapshot = MDC.getCopyOfContextMap();
            return () -> {
                Map<String, String> previous = MDC.getCopyOfContextMap();
                try {
                    if (snapshot != null) {
                        MDC.setContextMap(snapshot);
                    }
                    runnable.run();
                } finally {
                    if (previous == null) {
                        MDC.clear();
                    } else {
                        MDC.setContextMap(previous);
                    }
                }
            };
        }
    }
}