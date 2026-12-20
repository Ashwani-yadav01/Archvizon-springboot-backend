package com.archvizon.controller;

import com.archvizon.dto.request.*;
import com.archvizon.dto.response.ApiResponse;
import com.archvizon.entity.User;
import com.archvizon.exception.ResourceNotFoundException;
import com.archvizon.repository.UserRepository;
import com.archvizon.security.UserPrincipal;
import com.archvizon.service.interfaces.OrganizationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/organizations")
@RequiredArgsConstructor
public class OrganizationController {

    private final OrganizationService organizationService;
    private final UserRepository userRepository;

    private User getUser(UserPrincipal principal) {
        return userRepository.findById(principal.getId())
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('FIRM_OWNER', 'ADMIN')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createOrganization(
        @AuthenticationPrincipal UserPrincipal principal,
        @Valid @RequestBody CreateOrganizationRequest request
    ) {
        Map<String, Object> organization = organizationService.createOrganization(getUser(principal), request);
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success("Organization created successfully", Map.of("organization", organization)));
    }

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getMyOrganization(
        @AuthenticationPrincipal UserPrincipal principal
    ) {
        Map<String, Object> organization = organizationService.getMyOrganization(getUser(principal));
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("organization", organization);
        return ResponseEntity.ok(ApiResponse.success("Organization details retrieved successfully", data));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('FIRM_OWNER', 'ADMIN')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> updateOrganization(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id,
        @RequestBody UpdateOrganizationRequest request
    ) {
        Map<String, Object> organization = organizationService.updateOrganization(getUser(principal), id, request);
        return ResponseEntity.ok(ApiResponse.success("Organization updated successfully", Map.of("organization", organization)));
    }

    @PostMapping("/{id}/members")
    @PreAuthorize("hasAnyRole('FIRM_OWNER', 'ADMIN')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> addMember(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id,
        @RequestBody AddMemberRequest request
    ) {
        Map<String, Object> organization = organizationService.addMember(getUser(principal), id, request != null ? request.getEmail() : null);
        return ResponseEntity.ok(ApiResponse.success("Team member added successfully", Map.of("organization", organization)));
    }

    @PostMapping("/{id}/members/provision")
    @PreAuthorize("hasAnyRole('FIRM_OWNER', 'ADMIN')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> provisionMember(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id,
        @RequestBody ProvisionMemberRequest request
    ) {
        Map<String, Object> result = organizationService.provisionMember(getUser(principal), id, request);
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success("Team member provisioned successfully", result));
    }

    @PatchMapping("/{id}/members/{userId}/role")
    @PreAuthorize("hasAnyRole('FIRM_OWNER', 'ADMIN')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> updateMemberRole(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id,
        @PathVariable String userId,
        @Valid @RequestBody UpdateMemberRoleRequest request
    ) {
        Map<String, Object> organization = organizationService.updateMemberRole(getUser(principal), id, userId, request.getRole());
        return ResponseEntity.ok(ApiResponse.success("Team member role updated successfully", Map.of("organization", organization)));
    }

    @PatchMapping("/{id}/members/{userId}")
    @PreAuthorize("hasAnyRole('FIRM_OWNER', 'ADMIN')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> updateMember(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id,
        @PathVariable String userId,
        @RequestBody UpdateMemberRequest request
    ) {
        Map<String, Object> organization = organizationService.updateMember(getUser(principal), id, userId, request);
        return ResponseEntity.ok(ApiResponse.success("Team member updated successfully", Map.of("organization", organization)));
    }

    @DeleteMapping("/{id}/members/{userId}")
    @PreAuthorize("hasAnyRole('FIRM_OWNER', 'ADMIN')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> removeMember(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id,
        @PathVariable String userId
    ) {
        Map<String, Object> organization = organizationService.removeMember(getUser(principal), id, userId);
        return ResponseEntity.ok(ApiResponse.success("Team member removed successfully", Map.of("organization", organization)));
    }
}
