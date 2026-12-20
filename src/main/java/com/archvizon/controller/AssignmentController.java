package com.archvizon.controller;

import com.archvizon.dto.request.AssignMemberRequest;
import com.archvizon.dto.response.ApiResponse;
import com.archvizon.entity.User;
import com.archvizon.exception.ResourceNotFoundException;
import com.archvizon.repository.UserRepository;
import com.archvizon.security.UserPrincipal;
import com.archvizon.service.interfaces.AssignmentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/assignments")
@RequiredArgsConstructor
public class AssignmentController {

    private final AssignmentService assignmentService;
    private final UserRepository userRepository;

    private User getUser(UserPrincipal principal) {
        return userRepository.findById(principal.getId())
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<Map<String, Object>>> getProjectAssignments(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String projectId
    ) {
        List<Map<String, Object>> assignments = assignmentService.getProjectAssignments(getUser(principal), projectId);
        return ResponseEntity.ok(ApiResponse.success("Project assignments retrieved successfully", Map.of("assignments", assignments)));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('FIRM_OWNER', 'PROJECT_MANAGER', 'ADMIN')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> assignMember(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String projectId,
        @Valid @RequestBody AssignMemberRequest request
    ) {
        Map<String, Object> assignment = assignmentService.assignTeamMember(getUser(principal), projectId, request);
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success("Team member assigned successfully", Map.of("assignment", assignment)));
    }

    @DeleteMapping("/{assignmentId}")
    @PreAuthorize("hasAnyRole('FIRM_OWNER', 'PROJECT_MANAGER', 'ADMIN')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> removeAssignment(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String projectId,
        @PathVariable String assignmentId
    ) {
        assignmentService.removeAssignment(getUser(principal), projectId, assignmentId);
        return ResponseEntity.ok(ApiResponse.success("Assignment removed successfully", Map.of()));
    }
}
