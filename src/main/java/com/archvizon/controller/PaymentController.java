package com.archvizon.controller;

import com.archvizon.dto.response.ApiResponse;
import com.archvizon.service.interfaces.ChangeOrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/payments")
@RequiredArgsConstructor
public class PaymentController {

    private final ChangeOrderService changeOrderService;

    @PostMapping("/stripe/webhook")
    public ResponseEntity<ApiResponse<Map<String, Object>>> handleStripeWebhook(
        @RequestBody(required = false) byte[] rawBody,
        @RequestHeader(value = "Stripe-Signature", required = false) String signatureHeader
    ) {
        Map<String, Object> result = changeOrderService.handleStripeWebhook(rawBody, signatureHeader);
        return ResponseEntity.ok(ApiResponse.success("Webhook processed", result));
    }
}
