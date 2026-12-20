package com.archvizon.controller;

import com.archvizon.dto.response.ApiResponse;
import com.archvizon.entity.Project;
import com.archvizon.service.interfaces.DeliverableService;
import com.archvizon.service.interfaces.ProjectService;
import com.archvizon.service.interfaces.RealtimeService;
import com.archvizon.service.interfaces.ReviewService;
import com.archvizon.util.StreamResponseHelper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/review")
@RequiredArgsConstructor
public class ReviewController {

    private final ReviewService reviewService;
    private final RealtimeService realtimeService;

    @GetMapping("/{token}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getReviewPortal(@PathVariable String token) {
        Map<String, Object> data = reviewService.getReviewPortalData(token);
        return ResponseEntity.ok(ApiResponse.success("Client review portal loaded successfully", data));
    }

    @GetMapping(value = "/{token}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> streamReviewEvents(@PathVariable String token) {
        Project project = reviewService.getAuthorizedProjectByToken(token);
        SseEmitter emitter = realtimeService.subscribeProject(project.getId());
        return ResponseEntity.ok()
            .header(HttpHeaders.CACHE_CONTROL, "no-cache, no-transform")
            .header("X-Accel-Buffering", "no")
            .body(emitter);
    }

    @GetMapping("/{token}/invoice")
    public ResponseEntity<byte[]> downloadInvoice(@PathVariable String token) {
        ProjectService.InvoiceResult invoice = reviewService.getReviewInvoicePdf(token);
        return ResponseEntity.ok()
            .contentType(MediaType.APPLICATION_PDF)
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + invoice.filename() + "\"")
            .contentLength(invoice.buffer().length)
            .body(invoice.buffer());
    }

    @GetMapping("/{token}/deliverables/{deliverableId}/preview")
    public ResponseEntity<?> previewDeliverable(
        @PathVariable String token,
        @PathVariable String deliverableId,
        @RequestParam(value = "variant", required = false) String variant,
        @RequestParam(value = "format", required = false) String format
    ) {
        DeliverableService.DeliverableStreamResult details = reviewService.getReviewDeliverableStream(
            token, deliverableId, true, variant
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

    @GetMapping("/{token}/deliverables/{deliverableId}/original")
    public ResponseEntity<?> streamOriginalDeliverable(
        @PathVariable String token,
        @PathVariable String deliverableId,
        @RequestParam(value = "format", required = false) String format
    ) {
        DeliverableService.DeliverableStreamResult details = reviewService.getOriginalAssetStream(token, deliverableId);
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

    @GetMapping("/{token}/deliverables/{deliverableId}/download")
    public ResponseEntity<?> downloadDeliverable(
        @PathVariable String token,
        @PathVariable String deliverableId,
        @RequestParam(value = "format", required = false) String format
    ) {
        DeliverableService.DeliverableStreamResult details = reviewService.getReviewDeliverableStream(
            token, deliverableId, false, null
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

    @PostMapping(value = "/{token}/deliverables/{deliverableId}/revisions", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<Map<String, Object>>> submitRevisionMultipart(
        @PathVariable String token,
        @PathVariable String deliverableId,
        @RequestParam Map<String, String> params,
        @RequestPart(value = "file", required = false) MultipartFile file
    ) throws IOException {
        Map<String, Object> body = new HashMap<>(params != null ? params : Map.of());
        Map<String, Object> revision = reviewService.submitRevisionViaToken(token, deliverableId, body, file);
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success("Revision request submitted to Project Manager for review", Map.of("revision", revision)));
    }

    @PostMapping(value = "/{token}/deliverables/{deliverableId}/revisions")
    public ResponseEntity<ApiResponse<Map<String, Object>>> submitRevisionJson(
        @PathVariable String token,
        @PathVariable String deliverableId,
        @RequestBody(required = false) Map<String, Object> body
    ) throws IOException {
        Map<String, Object> revision = reviewService.submitRevisionViaToken(
            token, deliverableId, body != null ? body : Map.of(), null
        );
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success("Revision request submitted to Project Manager for review", Map.of("revision", revision)));
    }

    @GetMapping("/{token}/revisions/{revisionId}/attachment")
    public ResponseEntity<?> downloadRevisionAttachment(
        @PathVariable String token,
        @PathVariable String revisionId,
        @RequestParam(value = "format", required = false) String format
    ) {
        DeliverableService.DeliverableStreamResult details = reviewService.getRevisionAttachmentStream(token, revisionId);
        return StreamResponseHelper.buildDownloadOrStreamResponse(
            details.resolved(),
            details.mimeType(),
            "inline",
            details.originalName(),
            details.size(),
            null,
            format
        );
    }

    @PostMapping("/{token}/deliverables/{deliverableId}/approve")
    public ResponseEntity<ApiResponse<Map<String, Object>>> approveDeliverable(
        @PathVariable String token,
        @PathVariable String deliverableId,
        @RequestBody(required = false) Map<String, Object> body
    ) {
        Map<String, Object> deliverable = reviewService.approveDeliverableViaToken(
            token, deliverableId, body != null ? body : Map.of()
        );
        return ResponseEntity.ok(ApiResponse.success("Deliverable approved successfully", Map.of("deliverable", deliverable)));
    }

    @PostMapping("/{token}/change-orders/{changeOrderId}/respond")
    public ResponseEntity<ApiResponse<Map<String, Object>>> respondToChangeOrder(
        @PathVariable String token,
        @PathVariable String changeOrderId,
        @RequestBody(required = false) Map<String, Object> body
    ) {
        Map<String, Object> changeOrder = reviewService.respondToChangeOrderViaToken(
            token, changeOrderId, body != null ? body : Map.of()
        );
        String status = String.valueOf(changeOrder.get("status")).toLowerCase();
        return ResponseEntity.ok(ApiResponse.success("Change Order " + status + " successfully", Map.of("changeOrder", changeOrder)));
    }

    @PostMapping("/{token}/agreement/accept")
    public ResponseEntity<ApiResponse<Map<String, Object>>> acceptAgreement(
        @PathVariable String token,
        @RequestBody(required = false) Map<String, Object> body
    ) {
        Project.Agreement agreement = reviewService.acceptAgreementViaToken(token, body != null ? body : Map.of());
        return ResponseEntity.ok(ApiResponse.success("Project agreement accepted and locked", Map.of("agreement", agreement)));
    }
}
