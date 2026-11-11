package com.kangjian.cloud.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

@RestController
public class PingController {
    @GetMapping("/api/c/ping")
    public Map<String, Object> ping() {
        return Map.of("code", 200, "msg", "pong");
    }
}
