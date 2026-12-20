package com.archvizon.controller;

import com.archvizon.dto.request.PresignUploadRequest;
import com.archvizon.dto.response.ApiResponse;
import com.archvizon.entity.User;
import com.archvizon.exception.ResourceNotFoundException;
import com.archvizon.repository.UserRepository;
import com.archvizon.security.UserPrincipal;
import com.archvizon.service.interfaces.DeliverableService;
import com.archvizon.util.StreamResponseHelper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class DeliverableController {

    private final DeliverableService deliverableService;
    private final UserRepository userRepository;

    private User getUser(UserPrincipal principal) {
        return userRepository.findById(principal.getId())
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    @GetMapping("/projects/{projectId}/deliverables")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getProjectDeliverables(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String projectId,
        @RequestParam(value = "serviceRequestId", required = false) String serviceRequestId,
        @RequestParam(value = "deliverableType", required = false) String deliverableType
    ) {
        List<Map<String, Object>> deliverables = deliverableService.getProjectDeliverables(
            getUser(principal), projectId, serviceRequestId, deliverableType
        );
        return ResponseEntity.ok(ApiResponse.success(
            "Project deliverables retrieved successfully",
            Map.of("deliverables", deliverables)
        ));
    }

    @GetMapping("/deliverables/{id}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getDeliverableById(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id
    ) {
        Map<String, Object> result = deliverableService.getDeliverableById(getUser(principal), id);
        return ResponseEntity.ok(ApiResponse.success("Deliverable details retrieved successfully", result));
    }

    @PostMapping("/projects/{projectId}/deliverables/presign")
    public ResponseEntity<ApiResponse<Map<String, Object>>> presignDeliverableUpload(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String projectId,
        @RequestBody(required = false) PresignUploadRequest request
    ) {
        Map<String, Object> result = deliverableService.presignDeliverableUpload(
            getUser(principal), projectId, request != null ? request : new PresignUploadRequest()
        );
        return ResponseEntity.ok(ApiResponse.success("Deliverable upload URL generated", result));
    }

    @PostMapping("/projects/{projectId}/deliverables/confirm")
    public ResponseEntity<ApiResponse<Map<String, Object>>> confirmDeliverableUpload(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String projectId,
        @RequestBody Map<String, Object> body
    ) {
        Map<String, Object> deliverable = deliverableService.confirmDeliverableUpload(
            getUser(principal), projectId, body != null ? body : Map.of()
        );
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success("Deliverable uploaded successfully", Map.of("deliverable", deliverable)));
    }

    @PostMapping(value = "/projects/{projectId}/deliverables", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<Map<String, Object>>> uploadDeliverable(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String projectId,
        @RequestParam("file") MultipartFile file,
        @RequestParam Map<String, String> params
    ) throws IOException {
        Map<String, Object> deliverable = deliverableService.uploadDeliverable(
            getUser(principal), projectId, file, params != null ? params : new HashMap<>()
        );
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success("Deliverable uploaded successfully", Map.of("deliverable", deliverable)));
    }

    @PostMapping("/deliverables/{id}/versions/presign")
    public ResponseEntity<ApiResponse<Map<String, Object>>> presignVersionUpload(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id,
        @RequestBody(required = false) PresignUploadRequest request
    ) {
        Map<String, Object> result = deliverableService.presignVersionUpload(
            getUser(principal), id, request != null ? request : new PresignUploadRequest()
        );
        return ResponseEntity.ok(ApiResponse.success("Deliverable version upload URL generated", result));
    }

    @PostMapping("/deliverables/{id}/versions/confirm")
    public ResponseEntity<ApiResponse<Map<String, Object>>> confirmVersionUpload(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id,
        @RequestBody Map<String, Object> body
    ) {
        Map<String, Object> deliverable = deliverableService.confirmVersionUpload(
            getUser(principal), id, body != null ? body : Map.of()
        );
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success("New deliverable version uploaded successfully", Map.of("deliverable", deliverable)));
    }

    @PostMapping(value = "/deliverables/{id}/versions", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<Map<String, Object>>> uploadNewVersion(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id,
        @RequestParam("file") MultipartFile file,
        @RequestParam Map<String, String> params
    ) throws IOException {
        Map<String, Object> deliverable = deliverableService.uploadNewVersion(
            getUser(principal), id, file, params != null ? params : new HashMap<>()
        );
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success("New deliverable version uploaded successfully", Map.of("deliverable", deliverable)));
    }

    @PatchMapping("/deliverables/{id}/status")
    public ResponseEntity<ApiResponse<Map<String, Object>>> updateDeliverableStatus(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id,
        @RequestBody Map<String, String> body
    ) {
        String reviewStatus = body != null ? body.get("reviewStatus") : null;
        String notes = body != null ? body.getOrDefault("notes", "") : "";
        Map<String, Object> deliverable = deliverableService.updateDeliverableStatus(
            getUser(principal), id, reviewStatus, notes
        );
        return ResponseEntity.ok(ApiResponse.success(
            "Deliverable status updated successfully",
            Map.of("deliverable", deliverable)
        ));
    }

    @GetMapping("/deliverables/{id}/download")
    public ResponseEntity<?> downloadDeliverable(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id,
        @RequestParam(value = "format", required = false) String format
    ) {
        DeliverableService.DeliverableStreamResult details = deliverableService.getDeliverableStreamDetails(
            getUser(principal), id, false, null
        );
        return StreamResponseHelper.buildDownloadOrStreamResponse(
            details.resolved(),
            details.mimeType(),
            "attachment",
            details.originalName(),
            details.size(),
            null,
            format
        );
    }

    @GetMapping("/deliverables/{id}/preview")
    public ResponseEntity<?> previewDeliverable(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id,
        @RequestParam(value = "variant", required = false) String variant,
        @RequestParam(value = "format", required = false) String format
    ) {
        DeliverableService.DeliverableStreamResult details = deliverableService.getDeliverableStreamDetails(
            getUser(principal), id, true, variant
        );
        return StreamResponseHelper.buildDownloadOrStreamResponse(
            details.resolved(),
            details.mimeType(),
            "inline",
            details.originalName(),
            details.size(),
            "private, max-age=3600",
            format
        );
    }
}
