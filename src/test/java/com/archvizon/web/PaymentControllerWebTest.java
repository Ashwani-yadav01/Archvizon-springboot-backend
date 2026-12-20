package com.archvizon.web;

import com.archvizon.config.AppProperties;
import com.archvizon.controller.PaymentController;
import com.archvizon.entity.ChangeOrder;
import com.archvizon.exception.GlobalExceptionHandler;
import com.archvizon.repository.*;
import com.archvizon.service.impl.ChangeOrderServiceImpl;
import com.archvizon.service.interfaces.EmailService;
import com.archvizon.service.interfaces.NotificationService;
import com.archvizon.service.interfaces.RealtimeService;
import com.archvizon.util.PopulateHelper;
import com.archvizon.util.WorkspaceAccessHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Tag("web")
@ExtendWith(MockitoExtension.class)
class PaymentControllerWebTest {

    @Mock private ChangeOrderRepository changeOrderRepository;
    @Mock private RevisionRequestRepository revisionRequestRepository;
    @Mock private ProjectRepository projectRepository;
    @Mock private AssignmentRepository assignmentRepository;
    @Mock private ActivityLogRepository activityLogRepository;
    @Mock private UserRepository userRepository;
    @Mock private NotificationService notificationService;
    @Mock private EmailService emailService;
    @Mock private RealtimeService realtimeService;
    @Mock private WorkspaceAccessHelper workspaceAccessHelper;
    @Mock private PopulateHelper populateHelper;

    @Test
    @DisplayName("POST /api/v1/payments/stripe/webhook verifies HMAC-SHA256 and marks ChangeOrder PAID")
    void testStripeWebhookHmacVerification() throws Exception {
        AppProperties props = new AppProperties();
        props.getStripe().setWebhookSecret("whsec_test_secret_key");

        ChangeOrderServiceImpl service = new ChangeOrderServiceImpl(
            changeOrderRepository, revisionRequestRepository, projectRepository, assignmentRepository,
            activityLogRepository, userRepository, notificationService, emailService, realtimeService,
            workspaceAccessHelper, populateHelper, props, new ObjectMapper()
        );
        PaymentController controller = new PaymentController(service);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(new GlobalExceptionHandler(props))
            .build();

        String coId = "65f000000000000000000099";
        ChangeOrder co = ChangeOrder.builder().id(coId).projectId("65f000000000000000000001").paymentStatus("PENDING").build();
        when(changeOrderRepository.findById(coId)).thenReturn(Optional.of(co));
        when(changeOrderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        String payload = "{\"type\":\"checkout.session.completed\",\"data\":{\"object\":{\"id\":\"cs_test_1\",\"payment_intent\":\"pi_test_1\",\"metadata\":{\"changeOrderId\":\"" + coId + "\"}}}}";
        long ts = Instant.now().getEpochSecond();
        String sigHex = hmacHex("whsec_test_secret_key", ts + "." + payload);

        mockMvc.perform(post("/api/v1/payments/stripe/webhook")
                .header("Stripe-Signature", "t=" + ts + ",v1=deadbeef")
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
            .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/payments/stripe/webhook")
                .header("Stripe-Signature", "t=" + ts + ",v1=" + sigHex)
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.received").value(true));

        assertEquals("PAID", co.getPaymentStatus());
        assertEquals("STRIPE", co.getPaymentMethod());
        assertEquals("pi_test_1", co.getPaymentReference());
    }

    private String hmacHex(String secret, String message) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] raw = mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(raw.length * 2);
        for (byte b : raw) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
