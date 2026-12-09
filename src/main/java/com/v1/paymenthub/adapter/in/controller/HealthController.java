package com.v1.paymenthub.adapter.in.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
public class HealthController {

    private static final String VERSION = "0.0.1-SNAPSHOT";

    private final Instant startupInstant = Instant.now();

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "UP");
        body.put("version", VERSION);
        body.put("uptime", uptime());
        return ResponseEntity.ok(body);
    }

    private String uptime() {
        long seconds = ChronoUnit.SECONDS.between(startupInstant, Instant.now());
        long minutes = seconds / 60;
        seconds = seconds % 60;
        long hours = minutes / 60;
        minutes = minutes % 60;
        return String.format("PT%dH%dM%dS", hours, minutes, seconds);
    }
}
