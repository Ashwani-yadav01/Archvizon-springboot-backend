package com.archvizon.controller;

import com.archvizon.dto.response.ApiResponse;
import com.archvizon.service.interfaces.EmailService;
import com.archvizon.service.interfaces.StorageService;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.lang.management.ManagementFactory;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class HealthController {

    private final MongoTemplate mongoTemplate;
    private final StorageService storageService;
    private final EmailService emailService;

    @GetMapping("/health")
    public ResponseEntity<ApiResponse<Map<String, Object>>> healthCheck() {
        boolean dbConnected = false;
        try {
            mongoTemplate.executeCommand(new Document("ping", 1));
            dbConnected = true;
        } catch (Exception ignored) {
            dbConnected = false;
        }

        double uptimeSeconds = ManagementFactory.getRuntimeMXBean().getUptime() / 1000.0;
        String storageProvider = String.valueOf(storageService.getStorageInfo().getOrDefault("provider", "local"));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("status", dbConnected ? "healthy" : "unhealthy");
        payload.put("database", dbConnected ? "connected" : "disconnected");
        payload.put("timestamp", Instant.now().toString());
        payload.put("uptime", uptimeSeconds);
        payload.put("storageProvider", storageProvider);
        payload.put("emailConfigured", emailService.isConfigured());

        if (!dbConnected) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ApiResponse.<Map<String, Object>>builder()
                    .success(false)
                    .message("Archvizon API degraded: database disconnected")
                    .data(payload)
                    .build());
        }

        return ResponseEntity.ok(ApiResponse.success("Archvizon API is operational", payload));
    }
}
