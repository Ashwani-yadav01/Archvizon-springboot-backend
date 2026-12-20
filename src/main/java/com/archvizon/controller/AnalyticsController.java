package com.archvizon.controller;

import com.archvizon.dto.response.ApiResponse;
import com.archvizon.security.UserPrincipal;
import com.archvizon.service.interfaces.AnalyticsService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/analytics")
@RequiredArgsConstructor
public class AnalyticsController {

    private final AnalyticsService analyticsService;

    @GetMapping("/overview")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getOverview(
            @AuthenticationPrincipal UserPrincipal principal) {
        Map<String, Object> overview = analyticsService.getOverviewMetrics(principal);
        return ResponseEntity.ok(ApiResponse.success("Overview metrics retrieved successfully", Map.of("overview", overview)));
    }

    @GetMapping("/status-distribution")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getStatusDistribution(
            @AuthenticationPrincipal UserPrincipal principal) {
        Map<String, Integer> distribution = analyticsService.getStatusDistribution(principal);
        return ResponseEntity.ok(ApiResponse.success("Status distribution retrieved successfully", Map.of("distribution", distribution)));
    }

    @GetMapping("/services")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getServiceDemand(
            @AuthenticationPrincipal UserPrincipal principal) {
        Map<String, Integer> services = analyticsService.getServiceDemand(principal);
        return ResponseEntity.ok(ApiResponse.success("Service demand retrieved successfully", Map.of("services", services)));
    }

    @GetMapping("/velocity")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getArtistVelocity(
            @AuthenticationPrincipal UserPrincipal principal) {
        List<Map<String, Object>> velocity = analyticsService.getArtistVelocity(principal);
        return ResponseEntity.ok(ApiResponse.success("Artist velocity metrics retrieved successfully", Map.of("velocity", velocity)));
    }

    @GetMapping("/risks")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getDeadlineRisks(
            @AuthenticationPrincipal UserPrincipal principal) {
        Map<String, Object> risks = analyticsService.getDeadlineRisks(principal);
        return ResponseEntity.ok(ApiResponse.success("Deadline risk metrics retrieved successfully", Map.of("risks", risks)));
    }
}
