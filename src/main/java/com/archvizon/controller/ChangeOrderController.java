package com.archvizon.controller;

import com.archvizon.dto.request.CreateChangeOrderRequest;
import com.archvizon.dto.request.RecordPaymentRequest;
import com.archvizon.dto.request.RespondChangeOrderRequest;
import com.archvizon.dto.response.ApiResponse;
import com.archvizon.entity.ChangeOrder;
import com.archvizon.entity.User;
import com.archvizon.exception.ResourceNotFoundException;
import com.archvizon.repository.UserRepository;
import com.archvizon.security.UserPrincipal;
import com.archvizon.service.interfaces.ChangeOrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ChangeOrderController {

    private final ChangeOrderService changeOrderService;
    private final UserRepository userRepository;

    private User getUser(UserPrincipal principal) {
        return userRepository.findById(principal.getId())
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    @GetMapping("/projects/{projectId}/change-orders")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getProjectChangeOrders(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String projectId
    ) {
        Map<String, Object> result = changeOrderService.getProjectChangeOrders(getUser(principal), projectId);
        return ResponseEntity.ok(ApiResponse.success("Project change orders retrieved successfully", result));
    }

    @PostMapping("/projects/{projectId}/change-orders")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createChangeOrder(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String projectId,
        @RequestBody CreateChangeOrderRequest request
    ) {
        Map<String, Object> changeOrder = changeOrderService.createChangeOrder(getUser(principal), projectId, request);
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success("Change Order created and sent for client approval", Map.of("changeOrder", changeOrder)));
    }

    @PostMapping("/change-orders/{changeOrderId}/respond")
    public ResponseEntity<ApiResponse<Map<String, Object>>> respondToChangeOrder(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String changeOrderId,
        @RequestBody RespondChangeOrderRequest request
    ) {
        Map<String, Object> changeOrder = changeOrderService.respondToChangeOrder(getUser(principal), changeOrderId, request);
        String status = String.valueOf(changeOrder.get("status")).toLowerCase();
        return ResponseEntity.ok(ApiResponse.success("Change Order " + status + " successfully", Map.of("changeOrder", changeOrder)));
    }

    @PatchMapping("/change-orders/{changeOrderId}/payment")
    public ResponseEntity<ApiResponse<Map<String, Object>>> recordPayment(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String changeOrderId,
        @RequestBody(required = false) RecordPaymentRequest request
    ) {
        ChangeOrder changeOrder = changeOrderService.recordPayment(
            getUser(principal), changeOrderId, request != null ? request : new RecordPaymentRequest()
        );
        return ResponseEntity.ok(ApiResponse.success("Change Order payment status updated", Map.of("changeOrder", changeOrder)));
    }

    @PostMapping("/change-orders/{changeOrderId}/checkout")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createCheckoutSession(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String changeOrderId,
        @RequestBody(required = false) Map<String, String> body
    ) {
        String successUrl = body != null ? body.get("successUrl") : null;
        String cancelUrl = body != null ? body.get("cancelUrl") : null;
        Map<String, Object> session = changeOrderService.createStripeCheckoutSession(
            getUser(principal), changeOrderId, successUrl, cancelUrl
        );
        return ResponseEntity.ok(ApiResponse.success("Checkout session initialized", session));
    }
}
