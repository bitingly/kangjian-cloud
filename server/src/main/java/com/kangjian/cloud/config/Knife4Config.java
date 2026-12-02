package com.kangjian.cloud.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class Knife4Config {

    @Bean
    public OpenAPI kangjianOpenApi() {
        // ★ 不填个人姓名/邮箱:接口文档是对外可见的,写个人信息等于跟着 /v3/api-docs 一起公开
        return new OpenAPI()
                .info(new Info()
                        .title("康检云 · 体检管理平台接口文档")
                        .description("C 端 /api/c/** + MIS 端 /api/admin/**")
                        .version("1.0.0"));
    }
}
