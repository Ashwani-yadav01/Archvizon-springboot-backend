package com.archvizon.controller;

import com.archvizon.dto.request.CreateProjectRequest;
import com.archvizon.dto.request.RespondClarificationRequest;
import com.archvizon.dto.request.UpdateProjectRequest;
import com.archvizon.dto.request.UpdateProjectStatusRequest;
import com.archvizon.dto.response.ApiResponse;
import com.archvizon.entity.Project;
import com.archvizon.entity.User;
import com.archvizon.exception.ResourceNotFoundException;
import com.archvizon.repository.UserRepository;
import com.archvizon.security.UserPrincipal;
import com.archvizon.service.interfaces.ProjectService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/projects")
@RequiredArgsConstructor
public class ProjectController {

    private final ProjectService projectService;
    private final UserRepository userRepository;

    private User getUser(UserPrincipal principal) {
        return userRepository.findById(principal.getId())
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('FIRM_OWNER', 'ADMIN')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createProject(
        @AuthenticationPrincipal UserPrincipal principal,
        @Valid @RequestBody CreateProjectRequest request
    ) {
        Map<String, Object> result = projectService.createProject(getUser(principal), request);
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success("Project created successfully", result));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<Map<String, Object>>> getProjects(
        @AuthenticationPrincipal UserPrincipal principal,
        @RequestParam(required = false) String status,
        @RequestParam(required = false) String propertyType,
        @RequestParam(required = false) String search,
        @RequestParam(required = false) String ownerId,
        @RequestParam(required = false) String assignedTo,
        @RequestParam(defaultValue = "1") int page,
        @RequestParam(defaultValue = "10") int limit
    ) {
        Map<String, Object> result = projectService.getProjects(getUser(principal), page, limit, status, propertyType, search, ownerId, assignedTo);
        return ResponseEntity.ok(ApiResponse.success("Projects retrieved successfully", result));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getProjectById(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id
    ) {
        Map<String, Object> result = projectService.getProjectById(getUser(principal), id);
        return ResponseEntity.ok(ApiResponse.success("Project details retrieved successfully", result));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<Project>> updateProject(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id,
        @Valid @RequestBody UpdateProjectRequest request
    ) {
        Project project = projectService.updateProject(getUser(principal), id, request);
        return ResponseEntity.ok(ApiResponse.success("Project updated successfully", project));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> deleteProject(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id
    ) {
        projectService.deleteProject(getUser(principal), id);
        return ResponseEntity.ok(ApiResponse.success("Project deleted successfully", Map.of()));
    }

    @PostMapping("/{id}/submit")
    public ResponseEntity<ApiResponse<Project>> submitProject(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id
    ) {
        Project project = projectService.submitProject(getUser(principal), id);
        return ResponseEntity.ok(ApiResponse.success("Project submitted for production review successfully", project));
    }

    @PostMapping("/{id}/duplicate")
    public ResponseEntity<ApiResponse<Map<String, Object>>> duplicateProject(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id
    ) {
        Map<String, Object> result = projectService.duplicateProject(getUser(principal), id);
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success("Project duplicated successfully", result));
    }

    @RequestMapping(value = "/{id}/thumbnail", method = {RequestMethod.PATCH, RequestMethod.PUT})
    public ResponseEntity<ApiResponse<Map<String, Object>>> updateThumbnail(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id,
        @RequestBody Map<String, String> body
    ) {
        String thumbnailUrl = body != null ? body.get("thumbnailUrl") : "";
        Project project = projectService.updateThumbnail(getUser(principal), id, thumbnailUrl);
        return ResponseEntity.ok(ApiResponse.success("Project thumbnail updated", Map.of("project", project)));
    }

    @PostMapping("/{id}/agreement/lock")
    public ResponseEntity<ApiResponse<Map<String, Object>>> lockAgreement(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id
    ) {
        Project project = projectService.lockAgreement(getUser(principal), id);
        return ResponseEntity.ok(ApiResponse.success("Project agreement locked successfully", Map.of("project", project)));
    }

    @PostMapping("/{id}/client-invites")
    @PreAuthorize("hasAnyRole('FIRM_OWNER', 'PROJECT_MANAGER', 'ADMIN')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> inviteClient(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id,
        @RequestBody Map<String, String> body
    ) {
        String email = body != null ? body.get("email") : null;
        String clientName = body != null ? body.getOrDefault("clientName", "") : "";
        Map<String, Object> result = projectService.inviteExternalClient(getUser(principal), id, email, clientName);
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success("External client invitation sent", result));
    }

    @GetMapping("/{id}/invoice")
    public ResponseEntity<byte[]> downloadInvoice(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id
    ) {
        ProjectService.InvoiceResult invoice = projectService.generateProjectInvoice(getUser(principal), id);
        return ResponseEntity.ok()
            .contentType(MediaType.APPLICATION_PDF)
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + invoice.filename() + "\"")
            .contentLength(invoice.buffer().length)
            .body(invoice.buffer());
    }

    @PostMapping("/{id}/review-link")
    public ResponseEntity<ApiResponse<Map<String, Object>>> generateReviewLink(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id
    ) {
        Map<String, Object> reviewLink = projectService.generateReviewLink(getUser(principal), id);
        return ResponseEntity.ok(ApiResponse.success("Client review link generated successfully", Map.of("reviewLink", reviewLink)));
    }

    @DeleteMapping("/{id}/review-link")
    public ResponseEntity<ApiResponse<Map<String, Object>>> revokeReviewLink(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id
    ) {
        Map<String, Object> reviewLink = projectService.revokeReviewLink(getUser(principal), id);
        return ResponseEntity.ok(ApiResponse.success("Client review link revoked successfully", Map.of("reviewLink", reviewLink)));
    }

    @PostMapping("/{id}/review-link/send")
    public ResponseEntity<ApiResponse<Map<String, Object>>> sendReviewLinkEmail(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id,
        @RequestBody Map<String, String> body
    ) {
        String recipientEmail = body != null ? body.get("recipientEmail") : null;
        String message = body != null ? body.getOrDefault("message", "") : "";
        Map<String, Object> result = projectService.sendReviewLinkEmail(getUser(principal), id, recipientEmail, message);
        return ResponseEntity.ok(ApiResponse.success("Client review link dispatched", result));
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<ApiResponse<Map<String, Object>>> updateProjectStatus(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id,
        @Valid @RequestBody UpdateProjectStatusRequest request
    ) {
        Project project = projectService.updateProjectStatus(getUser(principal), id, request);
        return ResponseEntity.ok(ApiResponse.success("Project status updated successfully", Map.of("project", project)));
    }

    @PostMapping("/{id}/clarification/respond")
    public ResponseEntity<ApiResponse<Map<String, Object>>> respondToClarification(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id,
        @Valid @RequestBody RespondClarificationRequest request
    ) {
        Project project = projectService.respondToClarification(getUser(principal), id, request);
        return ResponseEntity.ok(ApiResponse.success("Clarification submitted successfully", Map.of("project", project)));
    }
}
