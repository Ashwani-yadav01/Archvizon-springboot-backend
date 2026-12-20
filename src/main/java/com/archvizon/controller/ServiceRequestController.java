package com.archvizon.controller;

import com.archvizon.dto.request.AddServiceRequestDto;
import com.archvizon.dto.response.ApiResponse;
import com.archvizon.entity.ServiceRequest;
import com.archvizon.entity.User;
import com.archvizon.exception.ResourceNotFoundException;
import com.archvizon.repository.UserRepository;
import com.archvizon.security.UserPrincipal;
import com.archvizon.service.interfaces.ServiceRequestService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/service-requests")
@RequiredArgsConstructor
public class ServiceRequestController {

    private final ServiceRequestService serviceRequestService;
    private final UserRepository userRepository;

    private User getUser(UserPrincipal principal) {
        return userRepository.findById(principal.getId())
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<ServiceRequest>> addServiceRequest(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String projectId,
        @Valid @RequestBody AddServiceRequestDto request
    ) {
        ServiceRequest serviceRequest = serviceRequestService.addServiceRequest(getUser(principal), projectId, request);
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success("Service request added successfully", serviceRequest));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<ServiceRequest>>> getProjectServiceRequests(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String projectId
    ) {
        List<ServiceRequest> serviceRequests = serviceRequestService.getServiceRequests(getUser(principal), projectId);
        return ResponseEntity.ok(ApiResponse.success("Service requests retrieved successfully", serviceRequests));
    }

    @PutMapping("/{serviceRequestId}")
    public ResponseEntity<ApiResponse<ServiceRequest>> updateServiceRequest(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String projectId,
        @PathVariable String serviceRequestId,
        @RequestBody AddServiceRequestDto request
    ) {
        ServiceRequest serviceRequest = serviceRequestService.updateServiceRequest(getUser(principal), projectId, serviceRequestId, request);
        return ResponseEntity.ok(ApiResponse.success("Service request updated successfully", serviceRequest));
    }

    @DeleteMapping("/{serviceRequestId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> deleteServiceRequest(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String projectId,
        @PathVariable String serviceRequestId
    ) {
        serviceRequestService.deleteServiceRequest(getUser(principal), projectId, serviceRequestId);
        return ResponseEntity.ok(ApiResponse.success("Service request removed successfully", Map.of()));
    }
}
