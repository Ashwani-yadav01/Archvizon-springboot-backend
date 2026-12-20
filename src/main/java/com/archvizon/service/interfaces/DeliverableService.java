package com.archvizon.service.interfaces;

import com.archvizon.dto.request.PresignUploadRequest;
import com.archvizon.entity.User;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;

public interface DeliverableService {

    record DeliverableStreamResult(
        StorageService.ResolvedDownload resolved,
        String mimeType,
        String originalName,
        Long size,
        Integer version,
        String title
    ) {}

    List<Map<String, Object>> getProjectDeliverables(User user, String projectId, String serviceRequestId, String deliverableType);

    Map<String, Object> getDeliverableById(User user, String deliverableId);

    Map<String, Object> uploadDeliverable(User user, String projectId, MultipartFile file, Map<String, String> metadata) throws IOException;

    Map<String, Object> uploadNewVersion(User user, String deliverableId, MultipartFile file, Map<String, String> metadata) throws IOException;

    Map<String, Object> presignDeliverableUpload(User user, String projectId, PresignUploadRequest request);

    Map<String, Object> confirmDeliverableUpload(User user, String projectId, Map<String, Object> payload);

    Map<String, Object> presignVersionUpload(User user, String deliverableId, PresignUploadRequest request);

    Map<String, Object> confirmVersionUpload(User user, String deliverableId, Map<String, Object> payload);

    Map<String, Object> updateDeliverableStatus(User user, String deliverableId, String reviewStatus, String notes);

    DeliverableStreamResult getDeliverableStreamDetails(User user, String deliverableId, boolean isPreview, String variant);
}
