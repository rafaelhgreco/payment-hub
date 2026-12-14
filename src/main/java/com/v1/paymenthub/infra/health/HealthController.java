package com.v1.paymenthub.infra.health;

import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.AvailabilityState;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Cross-cutting health check endpoint.
 * Part of infra - not owned by any module.
 */
@RestController
public class HealthController {

    private static final String VERSION = "0.0.1-SNAPSHOT";

    private final Instant startupInstant = Instant.now();
    private final ApplicationAvailability applicationAvailability;

    public HealthController(ApplicationAvailability applicationAvailability) {
        this.applicationAvailability = applicationAvailability;
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> body = new LinkedHashMap<>();
        
        // Liveness: process is alive
        body.put("status", "UP");
        body.put("version", VERSION);
        body.put("uptime", uptime());
        
        // Readiness: check application state
        AvailabilityState livenessState = applicationAvailability.getLivenessState();
        AvailabilityState readinessState = applicationAvailability.getReadinessState();
        body.put("liveness", livenessState.toString());
        body.put("readiness", readinessState.toString());
        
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