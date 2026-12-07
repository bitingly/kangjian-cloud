package com.kangjian.cloud.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MyBatisPlusConfig {
   @Bean
   public MybatisPlusInterceptor mybatisPlusInterceptor() {
      MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
      // 乐观锁必须排在分页之前:MP 的内拦截器是按加入顺序串起来的,
      //   分页插件会把 SQL 改写成 count + limit,放在它后面就改不到原语句了。
      // 只对实体里标了 @Version 且值非 null 的 updateById/update 生效,
      //   没带 version 的局部更新照旧 —— 所以不是全局行为变化。
      interceptor.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
      interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
      return interceptor;
   }
}
