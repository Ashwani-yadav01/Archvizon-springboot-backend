package com.archvizon.service.interfaces;

import com.archvizon.entity.Project;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;

public interface ReviewService {

    Project getAuthorizedProjectByToken(String token);

    Map<String, Object> getReviewPortalData(String token);

    DeliverableService.DeliverableStreamResult getReviewDeliverableStream(
        String token,
        String deliverableId,
        boolean isPreview,
        String variant
    );

    DeliverableService.DeliverableStreamResult getOriginalAssetStream(String token, String deliverableId);

    DeliverableService.DeliverableStreamResult getRevisionAttachmentStream(String token, String revisionId);

    Map<String, Object> submitRevisionViaToken(String token, String deliverableId, Map<String, Object> body, MultipartFile file) throws IOException;

    Map<String, Object> respondToChangeOrderViaToken(String token, String changeOrderId, Map<String, Object> body);

    Map<String, Object> approveDeliverableViaToken(String token, String deliverableId, Map<String, Object> body);

    Project.Agreement acceptAgreementViaToken(String token, Map<String, Object> body);

    ProjectService.InvoiceResult getReviewInvoicePdf(String token);
}
