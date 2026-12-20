package com.archvizon.unit;

import com.archvizon.entity.ChangeOrder;
import com.archvizon.entity.Deliverable;
import com.archvizon.entity.Project;
import com.archvizon.entity.RevisionRequest;
import com.archvizon.entity.Workspace;
import com.archvizon.repository.RevisionRequestRepository;
import com.archvizon.service.impl.InvoiceServiceImpl;
import com.archvizon.util.CommercialSummaryHelper;
import com.archvizon.util.RevisionHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class CommercialAndInvoiceUnitTest {

    @Mock
    private RevisionRequestRepository revisionRequestRepository;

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
}
