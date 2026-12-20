package com.archvizon.controller;

import com.archvizon.dto.request.AssessRevisionRequest;
import com.archvizon.dto.request.RequestRevisionRequest;
import com.archvizon.dto.request.RespondRevisionRequest;
import com.archvizon.dto.response.ApiResponse;
import com.archvizon.entity.Project;
import com.archvizon.entity.User;
import com.archvizon.exception.ResourceNotFoundException;
import com.archvizon.repository.UserRepository;
import com.archvizon.security.UserPrincipal;
import com.archvizon.service.interfaces.RevisionService;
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
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class RevisionController {

    private final RevisionService revisionService;
    private final UserRepository userRepository;

    private User getUser(UserPrincipal principal) {
        return userRepository.findById(principal.getId())
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    @PostMapping("/deliverables/{deliverableId}/revisions")
    public ResponseEntity<ApiResponse<Map<String, Object>>> requestRevision(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String deliverableId,
        @Valid @RequestBody RequestRevisionRequest request
    ) {
        Map<String, Object> revision = revisionService.requestRevision(getUser(principal), deliverableId, request);
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success("Revision requested successfully", Map.of("revision", revision)));
    }

    @GetMapping("/deliverables/{deliverableId}/revisions")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getDeliverableRevisions(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String deliverableId
    ) {
        List<Map<String, Object>> revisions = revisionService.getDeliverableRevisions(getUser(principal), deliverableId);
        return ResponseEntity.ok(ApiResponse.success(
            "Deliverable revisions retrieved successfully",
            Map.of("revisions", revisions)
        ));
    }

    @GetMapping("/projects/{projectId}/revisions")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getProjectRevisions(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String projectId
    ) {
        List<Map<String, Object>> revisions = revisionService.getProjectRevisions(getUser(principal), projectId);
        return ResponseEntity.ok(ApiResponse.success(
            "Project revisions retrieved successfully",
            Map.of("revisions", revisions)
        ));
    }

    @PatchMapping("/revisions/{revisionId}/respond")
    public ResponseEntity<ApiResponse<Map<String, Object>>> respondToRevision(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String revisionId,
        @Valid @RequestBody RespondRevisionRequest request
    ) {
        Map<String, Object> revision = revisionService.respondToRevision(getUser(principal), revisionId, request);
        return ResponseEntity.ok(ApiResponse.success(
            "Revision response recorded successfully",
            Map.of("revision", revision)
        ));
    }

    @PatchMapping("/revisions/{revisionId}/assess")
    public ResponseEntity<ApiResponse<Map<String, Object>>> assessRevision(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String revisionId,
        @RequestBody AssessRevisionRequest request
    ) {
        Map<String, Object> revision = revisionService.assessRevision(getUser(principal), revisionId, request);
        return ResponseEntity.ok(ApiResponse.success(
            "Revision scope assessment saved successfully",
            Map.of("revision", revision)
        ));
    }

    @PostMapping("/deliverables/{deliverableId}/approve")
    public ResponseEntity<ApiResponse<Map<String, Object>>> approveDeliverable(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String deliverableId
    ) {
        Map<String, Object> deliverable = revisionService.approveDeliverable(getUser(principal), deliverableId);
        return ResponseEntity.ok(ApiResponse.success(
            "Deliverable approved successfully",
            Map.of("deliverable", deliverable)
        ));
    }

    @PostMapping("/projects/{projectId}/complete")
    @PreAuthorize("hasAnyRole('PROJECT_MANAGER', 'ADMIN', 'FIRM_OWNER')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> completeProject(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String projectId
    ) {
        Project project = revisionService.completeProject(getUser(principal), projectId);
        return ResponseEntity.ok(ApiResponse.success(
            "Project marked as completed successfully",
            Map.of("project", project)
        ));
    }
}
