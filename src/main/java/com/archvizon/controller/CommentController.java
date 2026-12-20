package com.archvizon.controller;

import com.archvizon.dto.request.AddCommentRequest;
import com.archvizon.dto.response.ApiResponse;
import com.archvizon.entity.User;
import com.archvizon.exception.ResourceNotFoundException;
import com.archvizon.repository.UserRepository;
import com.archvizon.security.UserPrincipal;
import com.archvizon.service.interfaces.CommentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class CommentController {

    private final CommentService commentService;
    private final UserRepository userRepository;

    private User getUser(UserPrincipal principal) {
        return userRepository.findById(principal.getId())
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    @GetMapping("/projects/{projectId}/comments")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getProjectComments(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String projectId,
        @RequestParam(value = "deliverableId", required = false) String deliverableId
    ) {
        List<Map<String, Object>> comments = commentService.getProjectComments(getUser(principal), projectId, deliverableId);
        return ResponseEntity.ok(ApiResponse.success("Comments retrieved successfully", Map.of("comments", comments)));
    }

    @PostMapping("/projects/{projectId}/comments")
    public ResponseEntity<ApiResponse<Map<String, Object>>> addComment(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String projectId,
        @Valid @RequestBody AddCommentRequest request
    ) {
        Map<String, Object> comment = commentService.addComment(getUser(principal), projectId, request);
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success("Comment added successfully", Map.of("comment", comment)));
    }

    @DeleteMapping({"/comments/{commentId}", "/projects/{projectId}/comments/{commentId}"})
    public ResponseEntity<ApiResponse<Void>> deleteComment(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable(value = "projectId", required = false) String projectId,
        @PathVariable String commentId
    ) {
        commentService.deleteComment(getUser(principal), commentId);
        return ResponseEntity.ok(ApiResponse.success("Comment deleted successfully", null));
    }
}
