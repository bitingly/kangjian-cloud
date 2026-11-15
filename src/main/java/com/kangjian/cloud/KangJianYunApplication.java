package com.kangjian.cloud;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@MapperScan("com.kangjian.cloud.**.mapper")
public class KangJianYunApplication {
    public static void main(String[] args) {
        SpringApplication.run(KangJianYunApplication.class, args);
    }
}