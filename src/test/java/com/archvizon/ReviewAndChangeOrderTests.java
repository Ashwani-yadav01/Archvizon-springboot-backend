package com.archvizon;

import com.archvizon.config.AppProperties;
import com.archvizon.controller.PaymentController;
import com.archvizon.entity.ChangeOrder;
import com.archvizon.entity.Deliverable;
import com.archvizon.entity.Project;
import com.archvizon.entity.RevisionRequest;
import com.archvizon.entity.Workspace;
import com.archvizon.exception.GlobalExceptionHandler;
import com.archvizon.repository.*;
import com.archvizon.service.impl.ChangeOrderServiceImpl;
import com.archvizon.service.impl.InvoiceServiceImpl;
import com.archvizon.service.interfaces.EmailService;
import com.archvizon.service.interfaces.NotificationService;
import com.archvizon.service.interfaces.RealtimeService;
import com.archvizon.util.CommercialSummaryHelper;
import com.archvizon.util.PopulateHelper;
import com.archvizon.util.RevisionHelper;
import com.archvizon.util.WorkspaceAccessHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ReviewAndChangeOrderTests {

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
    @DisplayName("CommercialSummaryHelper calculates included rounds and approved CO totals accurately")
    void testCommercialSummaryComputation() {
        Project project = Project.builder()
            .id("65f000000000000000000001")
            .agreement(Project.Agreement.builder()
                .budget(50000.0)
                .currency("INR")
                .includedRevisionRounds(2)
                .extraCameraAnglePrice(3000.0)
                .build())
            .build();

        List<RevisionRequest> revisions = List.of(
            RevisionRequest.builder().deliverableId("deliv1").assessment("INCLUDED").build(),
            RevisionRequest.builder().deliverableId("deliv2").assessment("INCLUDED").build(),
            RevisionRequest.builder().deliverableId("deliv3").assessment("STUDIO_CORRECTION").build()
        );
        List<ChangeOrder> cos = List.of(
            ChangeOrder.builder().status("APPROVED").additionalAmount(3000.0).paymentStatus("PAID").build(),
            ChangeOrder.builder().status("AWAITING_APPROVAL").additionalAmount(4500.0).paymentStatus("UNPAID").build()
        );

        Map<String, Object> summary = CommercialSummaryHelper.computeCommercialSummary(project, revisions, cos);
        assertEquals(50000.0, summary.get("originalPrice"));
        assertEquals(3000.0, summary.get("approvedAdditionalAmount"));
        assertEquals(53000.0, summary.get("revisedPrice"));
        assertEquals(2, summary.get("includedRevisionRounds"));
        assertEquals(2, summary.get("usedRevisionRounds"));
        assertEquals(0, summary.get("remainingRevisionRounds"));
        @SuppressWarnings("unchecked")
        Map<String, Object> counts = (Map<String, Object>) summary.get("counts");
        assertEquals(1, counts.get("studioCorrection"));
    }

    @Test
    @DisplayName("RevisionHelper validates pin bounds and picks latest deliverable per track")
    void testRevisionHelperPinAndTracks() {
        RevisionHelper helper = new RevisionHelper(revisionRequestRepository, new ObjectMapper());
        assertThrows(Exception.class, () -> helper.resolveRevisionPin("d1", Map.of("x", 150, "y", 20)));

        when(revisionRequestRepository.countByDeliverableIdAndPinXNotNull("d1")).thenReturn(2L);
        var pinRes = helper.resolveRevisionPin("d1", Map.of("x", 45.125, "y", 30.5, "locationLabel", "Balcony"));
        assertEquals(3, pinRes.pinNumber());
        assertEquals(45.13, pinRes.normalizedPin().getX());

        Deliverable v1 = Deliverable.builder().id("d1").version(1).build();
        Deliverable v2 = Deliverable.builder().id("d2").parentDeliverableId("d1").version(2).build();
        List<Deliverable> latest = RevisionHelper.getLatestDeliverablePerTrack(List.of(v1, v2));
        assertEquals(1, latest.size());
        assertEquals("d2", latest.get(0).getId());
    }

    @Test
    @DisplayName("InvoiceServiceImpl generates valid PDF 1.4 invoice bytes")
    void testInvoicePdfGeneration() {
        InvoiceServiceImpl invoiceService = new InvoiceServiceImpl();
        Project project = Project.builder()
            .id("65f000000000000000000001")
            .projectCode("AV-XYZ-GKP01")
            .name("Luxury Apartment, Gorakhpur")
            .agreement(Project.Agreement.builder().clientName("ABC Developers").budget(50000.0).currency("INR").build())
            .build();
        Workspace ws = Workspace.builder().name("XYZ Visualizations").build();
        List<ChangeOrder> cos = List.of(
            ChangeOrder.builder()
                .title("Poolside Night Camera")
                .status("APPROVED")
                .paymentStatus("PAID")
                .additionalAmount(3000.0)
                .currency("INR")
                .build()
        );

        byte[] pdf = invoiceService.generateProjectInvoicePdf(project, cos, ws, "Ramesh Sharma");
        String header = new String(pdf, 0, Math.min(pdf.length, 16), StandardCharsets.US_ASCII);
        assertTrue(header.startsWith("%PDF-1.4"));
        assertTrue(pdf.length > 500);
    }

    @Test
    @DisplayName("Stripe webhook verifies HMAC-SHA256 signature and updates ChangeOrder paymentStatus to PAID")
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

        // Invalid signature -> 400
        mockMvc.perform(post("/api/v1/payments/stripe/webhook")
                .header("Stripe-Signature", "t=" + ts + ",v1=deadbeef")
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
            .andExpect(status().isBadRequest());

        // Valid signature -> 200 and PAID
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
