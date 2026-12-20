package com.archvizon.controller;

import com.archvizon.constant.Roles;
import com.archvizon.dto.response.ApiResponse;
import com.archvizon.entity.User;
import com.archvizon.exception.ResourceNotFoundException;
import com.archvizon.repository.UserRepository;
import com.archvizon.security.UserPrincipal;
import com.archvizon.service.interfaces.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final UserRepository userRepository;

    private User getUser(UserPrincipal principal) {
        return userRepository.findById(principal.getId())
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<Map<String, Object>>> listUsers(
        @AuthenticationPrincipal UserPrincipal principal,
        @RequestParam(required = false) String role,
        @RequestParam(required = false) String search,
        @RequestParam(defaultValue = "1") int page,
        @RequestParam(defaultValue = "20") int limit
    ) {
        User actor = getUser(principal);
        String workspaceId = StringUtils.hasText(actor.getWorkspaceId()) ? actor.getWorkspaceId() : principal.getWorkspaceId();
        String organizationId = !Roles.ADMIN.equals(actor.getRole()) && StringUtils.hasText(actor.getOrganizationId())
            ? actor.getOrganizationId()
            : null;
        Map<String, Object> result = userService.listUsers(page, limit, role, search, organizationId, workspaceId);
        return ResponseEntity.ok(ApiResponse.success("Users retrieved successfully", result));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getUserById(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id
    ) {
        User actor = getUser(principal);
        User user = userService.getUserById(id, actor);
        return ResponseEntity.ok(ApiResponse.success("User retrieved successfully", Map.of("user", user)));
    }

    @PatchMapping("/{id}/role")
    public ResponseEntity<ApiResponse<Map<String, Object>>> updateUserRole(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id,
        @RequestBody Map<String, String> body
    ) {
        User actor = getUser(principal);
        String role = body != null ? body.get("role") : null;
        User user = userService.updateUserRole(id, role, actor);
        return ResponseEntity.ok(ApiResponse.success("User role updated successfully", Map.of("user", user)));
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<ApiResponse<Map<String, Object>>> updateUserStatus(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id,
        @RequestBody Map<String, String> body
    ) {
        User actor = getUser(principal);
        String status = body != null ? body.get("status") : null;
        if (status == null && body != null) {
            status = body.get("accountStatus");
        }
        User user = userService.updateUserStatus(id, status, actor);
        return ResponseEntity.ok(ApiResponse.success("User status updated successfully", Map.of("user", user)));
    }
}
