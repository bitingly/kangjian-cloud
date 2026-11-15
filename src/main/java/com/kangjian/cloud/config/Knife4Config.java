package com.kangjian.cloud.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class Knife4Config {

    @Bean
    public OpenAPI kangjianOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("康检云 · 体检管理平台接口文档")
                        .description("C 端 /api/c/** + MIS 端 /api/admin/**")
                        .version("1.0.0")
                        .contact(new Contact()
                                .name("雾恋")
                                .email("dazhuang52168@outlook.com")));
    }
}