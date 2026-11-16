package com.kangjian.cloud.controller;

import com.kangjian.cloud.security.UserContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

@RestController
public class PingController {
    @GetMapping("/api/c/ping")
    public Map<String, Object> ping() {
        System.out.println("当前登录用户 = " + UserContext.getUserId());
        return Map.of("code", 200, "msg", "pong");
    }
}
