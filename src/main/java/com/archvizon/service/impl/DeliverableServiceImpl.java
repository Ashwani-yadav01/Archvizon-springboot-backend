package com.archvizon.service.impl;

import com.archvizon.config.AppProperties;
import com.archvizon.constant.ProjectStatuses;
import com.archvizon.constant.Roles;
import com.archvizon.dto.request.PresignUploadRequest;
import com.archvizon.entity.ActivityLog;
import com.archvizon.entity.Asset;
import com.archvizon.entity.Deliverable;
import com.archvizon.entity.Project;
import com.archvizon.entity.User;
import com.archvizon.exception.BadRequestException;
import com.archvizon.exception.ForbiddenException;
import com.archvizon.exception.ResourceNotFoundException;
import com.archvizon.repository.ActivityLogRepository;
import com.archvizon.repository.AssetRepository;
import com.archvizon.repository.AssignmentRepository;
import com.archvizon.repository.DeliverableRepository;
import com.archvizon.repository.ProjectRepository;
import com.archvizon.service.interfaces.DeliverableService;
import com.archvizon.service.interfaces.ImageProcessingService;
import com.archvizon.service.interfaces.NotificationService;
import com.archvizon.service.interfaces.RealtimeService;
import com.archvizon.service.interfaces.StorageService;
import com.archvizon.util.FileValidationUtil;
import com.archvizon.util.ObjectIdValidator;
import com.archvizon.util.PopulateHelper;
import com.archvizon.util.WorkspaceAccessHelper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.*;

@Service
@RequiredArgsConstructor
public class DeliverableServiceImpl implements DeliverableService {

    private static final List<String> VALID_DELIVERABLE_TYPES = List.of(
        "IMAGE_RENDER", "STAGED_IMAGE", "WALKTHROUGH_VIDEO", "PANORAMA_360", "MODEL_3D"
    );
    private static final List<String> VALID_REVIEW_STATUSES = List.of(
        "PENDING_INTERNAL_REVIEW", "READY_FOR_OWNER", "REVISION_REQUESTED", "APPROVED"
    );
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final DeliverableRepository deliverableRepository;
    private final AssetRepository assetRepository;
    private final ProjectRepository projectRepository;
    private final AssignmentRepository assignmentRepository;
    private final ActivityLogRepository activityLogRepository;
    private final StorageService storageService;
    private final ImageProcessingService imageProcessingService;
    private final NotificationService notificationService;
    private final RealtimeService realtimeService;
    private final WorkspaceAccessHelper workspaceAccessHelper;
    private final PopulateHelper populateHelper;
    private final AppProperties appProperties;

    private enum AccessMode { VIEW, UPLOAD, MANAGE }

    private Project verifyProjectAccess(User user, String projectId, AccessMode mode) {
        String validProjectId = ObjectIdValidator.requireValid(projectId, "Invalid project ID format");
        Project project = projectRepository.findById(validProjectId)
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, project.getWorkspaceId(), "project");

        String userId = user.getId();
        boolean isOwner = userId.equals(project.getOwnerId());
        boolean isInvitedClient = project.getInvitedClientIds() != null && project.getInvitedClientIds().contains(userId);
        boolean isSameOrg = user.getOrganizationId() != null
            && project.getOrganizationId() != null
            && user.getOrganizationId().equals(project.getOrganizationId());

        if ("EXTERNAL_CLIENT".equals(user.getAccountType()) && !isInvitedClient && !isOwner) {
            throw new ForbiddenException("Access denied: You were not invited to this project");
        }

        if (mode == AccessMode.MANAGE) {
            if (Roles.FIRM_OWNER.equals(user.getRole())) {
                throw new ForbiddenException("Firm owners cannot release internal drafts; a Project Manager must release deliverables");
            }
            if (Roles.VISUALIZATION_ARTIST.equals(user.getRole())
                && !assignmentRepository.existsByProjectIdAndAssignedTo(project.getId(), userId)) {
                throw new ForbiddenException("Access denied: You must be assigned to this project");
            }
        } else if (mode == AccessMode.UPLOAD) {
            if (Roles.FIRM_OWNER.equals(user.getRole()) || Roles.PROJECT_MANAGER.equals(user.getRole())) {
                throw new ForbiddenException("Only assigned Visualization Artists can upload project deliverables");
            }
            if (Roles.VISUALIZATION_ARTIST.equals(user.getRole())
                && !assignmentRepository.existsByProjectIdAndAssignedTo(project.getId(), userId)) {
                throw new ForbiddenException("Access denied: You must be assigned to this project to upload deliverables");
            }
        } else {
            if (Roles.FIRM_OWNER.equals(user.getRole()) && !isOwner && !isSameOrg) {
                throw new ForbiddenException("Access denied: You do not have permission to view deliverables for this project");
            }
            if (Roles.VISUALIZATION_ARTIST.equals(user.getRole())
                && !assignmentRepository.existsByProjectIdAndAssignedTo(project.getId(), userId)) {
                throw new ForbiddenException("Access denied: You are not assigned to this project");
            }
        }

        return project;
    }

    @Override
    public List<Map<String, Object>> getProjectDeliverables(
        User user,
        String projectId,
        String serviceRequestId,
        String deliverableType
    ) {
        Project project = verifyProjectAccess(user, projectId, AccessMode.VIEW);
        List<Deliverable> list = deliverableRepository.findByProjectIdOrderByCreatedAtDesc(project.getId());

        List<Deliverable> filtered = list.stream()
            .filter(d -> !Roles.FIRM_OWNER.equals(user.getRole()) || !"PENDING_INTERNAL_REVIEW".equals(d.getReviewStatus()))
            .filter(d -> !ObjectIdValidator.isValid(serviceRequestId) || serviceRequestId.equals(d.getServiceRequestId()))
            .filter(d -> deliverableType == null || deliverableType.isBlank() || deliverableType.equals(d.getDeliverableType()))
            .toList();

        return populateHelper.populateDeliverables(filtered);
    }

    @Override
    public Map<String, Object> getDeliverableById(User user, String deliverableId) {
        String validId = ObjectIdValidator.requireValid(deliverableId, "Invalid deliverable ID format");
        Deliverable deliverable = deliverableRepository.findById(validId)
            .orElseThrow(() -> new ResourceNotFoundException("Deliverable not found"));

        verifyProjectAccess(user, deliverable.getProjectId(), AccessMode.VIEW);

        if (Roles.FIRM_OWNER.equals(user.getRole()) && "PENDING_INTERNAL_REVIEW".equals(deliverable.getReviewStatus())) {
            throw new ForbiddenException("This deliverable is currently undergoing internal quality review");
        }

        String rootId = deliverable.getParentDeliverableId() != null ? deliverable.getParentDeliverableId() : deliverable.getId();
        List<Deliverable> versions = deliverableRepository.findByIdOrParentDeliverableIdOrderByVersionDesc(rootId, rootId).stream()
            .filter(v -> !Roles.FIRM_OWNER.equals(user.getRole()) || !"PENDING_INTERNAL_REVIEW".equals(v.getReviewStatus()))
            .toList();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("deliverable", populateHelper.populateDeliverables(List.of(deliverable)).get(0));
        result.put("versions", populateHelper.populateDeliverables(versions));
        return result;
    }

    @Override
    public Map<String, Object> uploadDeliverable(
        User user,
        String projectId,
        MultipartFile file,
        Map<String, String> metadata
    ) throws IOException {
        Project project = verifyProjectAccess(user, projectId, AccessMode.UPLOAD);
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("No deliverable file provided for upload");
        }

        FileValidationUtil.validateMultipartFile(file, appProperties.getUpload().getMaxSizeMb());
        String workspaceId = project.getWorkspaceId() != null ? project.getWorkspaceId() : user.getWorkspaceId();
        workspaceAccessHelper.assertWorkspacePlanQuota(workspaceId, "storage", file.getSize());

        String deliverableType = nonBlankOr(metadata.get("deliverableType"), "IMAGE_RENDER");
        if (!VALID_DELIVERABLE_TYPES.contains(deliverableType)) {
            throw new BadRequestException("Invalid deliverable type '" + deliverableType + "'. Valid types: " + String.join(", ", VALID_DELIVERABLE_TYPES));
        }

        boolean isOwnerReady = "READY_FOR_OWNER".equals(metadata.get("reviewStatus"));
        String storageKey = storageService.storeProjectFile(project.getId(), file);

        try {
            byte[] fileBytes = file.getBytes();
            ImageProcessingService.VariantsResult variants = imageProcessingService.processAndSaveVariants(
                fileBytes, storageKey, file.getContentType(), file.getOriginalFilename(), project.getProjectCode()
            );

            Asset asset = Asset.builder()
                .projectId(project.getId())
                .workspaceId(workspaceId)
                .serviceRequestId(ObjectIdValidator.normalizeNullable(metadata.get("serviceRequestId")))
                .uploadedBy(user.getId())
                .storageKey(storageKey)
                .thumbnailStorageKey(variants != null && variants.thumbnailStorageKey() != null ? variants.thumbnailStorageKey() : "")
                .thumbnailMimeType(variants != null && variants.thumbnailMimeType() != null ? variants.thumbnailMimeType() : "")
                .watermarkedStorageKey(variants != null && variants.watermarkedStorageKey() != null ? variants.watermarkedStorageKey() : "")
                .watermarkedMimeType(variants != null && variants.watermarkedMimeType() != null ? variants.watermarkedMimeType() : "")
                .originalName(file.getOriginalFilename())
                .mimeType(file.getContentType())
                .size(file.getSize())
                .category("true".equalsIgnoreCase(metadata.get("isFinal")) ? "FINAL_DELIVERABLE" : "PREVIEW")
                .visibility(isOwnerReady ? "OWNER_VISIBLE" : "INTERNAL")
                .version(1)
                .build();
            Asset savedAsset = assetRepository.save(asset);

            Deliverable deliverable = Deliverable.builder()
                .projectId(project.getId())
                .workspaceId(workspaceId)
                .serviceRequestId(ObjectIdValidator.normalizeNullable(metadata.get("serviceRequestId")))
                .assetId(savedAsset.getId())
                .deliverableType(deliverableType)
                .version(1)
                .parentDeliverableId(null)
                .title(nonBlankOr(metadata.get("title"), file.getOriginalFilename()).trim())
                .notes(metadata.getOrDefault("notes", ""))
                .hostedTourUrl(metadata.getOrDefault("hostedTourUrl", "").trim())
                .originalAssetId(ObjectIdValidator.normalizeNullable(metadata.get("originalAssetId")))
                .metadata(parseMetadataMap(metadata.get("metadata"), new HashMap<>()))
                .uploadedBy(user.getId())
                .reviewStatus(isOwnerReady ? "READY_FOR_OWNER" : "PENDING_INTERNAL_REVIEW")
                .build();
            Deliverable savedDeliverable = deliverableRepository.save(deliverable);

            emitAndNotifyNewDeliverable(project, savedDeliverable, user, workspaceId, isOwnerReady, false, 1, false);
            return populateHelper.populateDeliverables(List.of(savedDeliverable)).get(0);
        } catch (RuntimeException ex) {
            storageService.deleteFile(storageKey);
            throw ex;
        }
    }

    @Override
    public Map<String, Object> uploadNewVersion(
        User user,
        String deliverableId,
        MultipartFile file,
        Map<String, String> metadata
    ) throws IOException {
        String validId = ObjectIdValidator.requireValid(deliverableId, "Invalid deliverable ID format");
        Deliverable previousDeliverable = deliverableRepository.findById(validId)
            .orElseThrow(() -> new ResourceNotFoundException("Deliverable track not found"));

        Project project = verifyProjectAccess(user, previousDeliverable.getProjectId(), AccessMode.UPLOAD);
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("No deliverable file provided for upload");
        }

        FileValidationUtil.validateMultipartFile(file, appProperties.getUpload().getMaxSizeMb());
        String workspaceId = project.getWorkspaceId() != null ? project.getWorkspaceId() : user.getWorkspaceId();
        workspaceAccessHelper.assertWorkspacePlanQuota(workspaceId, "storage", file.getSize());

        String rootId = previousDeliverable.getParentDeliverableId() != null
            ? previousDeliverable.getParentDeliverableId()
            : previousDeliverable.getId();
        int nextVersion = deliverableRepository.findTopByIdOrParentDeliverableIdOrderByVersionDesc(rootId, rootId)
            .map(d -> (d.getVersion() != null ? d.getVersion() : 1) + 1)
            .orElse(2);

        boolean isOwnerReady = "READY_FOR_OWNER".equals(metadata.get("reviewStatus"));
        String storageKey = storageService.storeProjectFile(project.getId(), file);

        try {
            byte[] fileBytes = file.getBytes();
            ImageProcessingService.VariantsResult variants = imageProcessingService.processAndSaveVariants(
                fileBytes, storageKey, file.getContentType(), file.getOriginalFilename(), project.getProjectCode()
            );

            Asset asset = Asset.builder()
                .projectId(project.getId())
                .workspaceId(workspaceId)
                .serviceRequestId(previousDeliverable.getServiceRequestId())
                .uploadedBy(user.getId())
                .storageKey(storageKey)
                .thumbnailStorageKey(variants != null && variants.thumbnailStorageKey() != null ? variants.thumbnailStorageKey() : "")
                .thumbnailMimeType(variants != null && variants.thumbnailMimeType() != null ? variants.thumbnailMimeType() : "")
                .watermarkedStorageKey(variants != null && variants.watermarkedStorageKey() != null ? variants.watermarkedStorageKey() : "")
                .watermarkedMimeType(variants != null && variants.watermarkedMimeType() != null ? variants.watermarkedMimeType() : "")
                .originalName(file.getOriginalFilename())
                .mimeType(file.getContentType())
                .size(file.getSize())
                .category("true".equalsIgnoreCase(metadata.get("isFinal")) ? "FINAL_DELIVERABLE" : "PREVIEW")
                .visibility(isOwnerReady ? "OWNER_VISIBLE" : "INTERNAL")
                .version(nextVersion)
                .build();
            Asset savedAsset = assetRepository.save(asset);

            String hostedTourUrl = metadata.containsKey("hostedTourUrl")
                ? (metadata.get("hostedTourUrl") != null ? metadata.get("hostedTourUrl").trim() : "")
                : (previousDeliverable.getHostedTourUrl() != null ? previousDeliverable.getHostedTourUrl() : "");
            String originalAssetId = ObjectIdValidator.isValid(metadata.get("originalAssetId"))
                ? metadata.get("originalAssetId")
                : previousDeliverable.getOriginalAssetId();

            Deliverable deliverable = Deliverable.builder()
                .projectId(project.getId())
                .workspaceId(workspaceId)
                .serviceRequestId(previousDeliverable.getServiceRequestId())
                .assetId(savedAsset.getId())
                .deliverableType(previousDeliverable.getDeliverableType())
                .version(nextVersion)
                .parentDeliverableId(rootId)
                .title(nonBlankOr(metadata.get("title"), previousDeliverable.getTitle()).trim())
                .notes(metadata.getOrDefault("notes", ""))
                .hostedTourUrl(hostedTourUrl)
                .originalAssetId(originalAssetId)
                .metadata(parseMetadataMap(metadata.get("metadata"), previousDeliverable.getMetadata()))
                .uploadedBy(user.getId())
                .reviewStatus(isOwnerReady ? "READY_FOR_OWNER" : "PENDING_INTERNAL_REVIEW")
                .build();
            Deliverable savedDeliverable = deliverableRepository.save(deliverable);

            emitAndNotifyNewDeliverable(project, savedDeliverable, user, workspaceId, isOwnerReady, true, nextVersion, false);
            return populateHelper.populateDeliverables(List.of(savedDeliverable)).get(0);
        } catch (RuntimeException ex) {
            storageService.deleteFile(storageKey);
            throw ex;
        }
    }

    @Override
    public Map<String, Object> presignDeliverableUpload(User user, String projectId, PresignUploadRequest request) {
        Project project = verifyProjectAccess(user, projectId, AccessMode.UPLOAD);
        FileValidationUtil.ValidatedMetadata validated = FileValidationUtil.validateUploadMetadata(
            request.getOriginalName(),
            request.getMimeType(),
            request.getSize(),
            appProperties.getUpload().getMaxSizeMb()
        );
        String workspaceId = project.getWorkspaceId() != null ? project.getWorkspaceId() : user.getWorkspaceId();
        workspaceAccessHelper.assertWorkspacePlanQuota(workspaceId, "storage", validated.size());

        if (!storageService.isS3Configured()) {
            return Map.of("mode", "local");
        }

        String storageKey = storageService.buildProjectStorageKey(project.getId(), request.getOriginalName());
        String uploadUrl = storageService.createPresignedUploadUrl(storageKey, validated.mimeType(), 600);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("mode", "s3");
        res.put("uploadUrl", uploadUrl);
        res.put("storageKey", storageKey);
        res.put("mimeType", validated.mimeType());
        res.put("expiresIn", 600);
        return res;
    }

    @Override
    public Map<String, Object> confirmDeliverableUpload(User user, String projectId, Map<String, Object> payload) {
        Project project = verifyProjectAccess(user, projectId, AccessMode.UPLOAD);
        ConfirmedFile confirmed = verifyAndValidateConfirmedFile(project, user, payload);

        String deliverableType = payload.get("deliverableType") != null ? String.valueOf(payload.get("deliverableType")) : "IMAGE_RENDER";
        if (!VALID_DELIVERABLE_TYPES.contains(deliverableType)) {
            throw new BadRequestException("Invalid deliverable type '" + deliverableType + "'. Valid types: " + String.join(", ", VALID_DELIVERABLE_TYPES));
        }

        boolean isOwnerReady = "READY_FOR_OWNER".equals(payload.get("reviewStatus"));
        String workspaceId = project.getWorkspaceId() != null ? project.getWorkspaceId() : user.getWorkspaceId();
        String srId = ObjectIdValidator.normalizeNullable(strVal(payload.get("serviceRequestId")));

        Asset asset = Asset.builder()
            .projectId(project.getId())
            .workspaceId(workspaceId)
            .serviceRequestId(srId)
            .uploadedBy(user.getId())
            .storageKey(confirmed.storageKey())
            .originalName(confirmed.originalName())
            .mimeType(confirmed.mimeType())
            .size(confirmed.actualSize())
            .category(isTruthy(payload.get("isFinal")) ? "FINAL_DELIVERABLE" : "PREVIEW")
            .visibility(isOwnerReady ? "OWNER_VISIBLE" : "INTERNAL")
            .version(1)
            .build();
        Asset savedAsset = assetRepository.save(asset);

        if (imageProcessingService.isImageAsset(confirmed.mimeType(), confirmed.originalName())
            && confirmed.actualSize() <= 25L * 1024 * 1024) {
            try {
                imageProcessingService.ensureVariantsForAsset(savedAsset, project.getProjectCode());
            } catch (Exception ignored) {}
        }

        Deliverable deliverable = Deliverable.builder()
            .projectId(project.getId())
            .workspaceId(workspaceId)
            .serviceRequestId(srId)
            .assetId(savedAsset.getId())
            .deliverableType(deliverableType)
            .version(1)
            .parentDeliverableId(null)
            .title(nonBlankOr(strVal(payload.get("title")), confirmed.originalName()).trim())
            .notes(strVal(payload.get("notes")) != null ? strVal(payload.get("notes")) : "")
            .hostedTourUrl(strVal(payload.get("hostedTourUrl")) != null ? strVal(payload.get("hostedTourUrl")).trim() : "")
            .originalAssetId(ObjectIdValidator.normalizeNullable(strVal(payload.get("originalAssetId"))))
            .metadata(parseMetadataObj(payload.get("metadata"), new HashMap<>()))
            .uploadedBy(user.getId())
            .reviewStatus(isOwnerReady ? "READY_FOR_OWNER" : "PENDING_INTERNAL_REVIEW")
            .build();
        Deliverable savedDeliverable = deliverableRepository.save(deliverable);

        emitAndNotifyNewDeliverable(project, savedDeliverable, user, workspaceId, isOwnerReady, false, 1, true);
        return populateHelper.populateDeliverables(List.of(savedDeliverable)).get(0);
    }

    @Override
    public Map<String, Object> presignVersionUpload(User user, String deliverableId, PresignUploadRequest request) {
        String validId = ObjectIdValidator.requireValid(deliverableId, "Invalid deliverable ID format");
        Deliverable previousDeliverable = deliverableRepository.findById(validId)
            .orElseThrow(() -> new ResourceNotFoundException("Deliverable track not found"));
        return presignDeliverableUpload(user, previousDeliverable.getProjectId(), request);
    }

    @Override
    public Map<String, Object> confirmVersionUpload(User user, String deliverableId, Map<String, Object> payload) {
        String validId = ObjectIdValidator.requireValid(deliverableId, "Invalid deliverable ID format");
        Deliverable previousDeliverable = deliverableRepository.findById(validId)
            .orElseThrow(() -> new ResourceNotFoundException("Deliverable track not found"));

        Project project = verifyProjectAccess(user, previousDeliverable.getProjectId(), AccessMode.UPLOAD);
        ConfirmedFile confirmed = verifyAndValidateConfirmedFile(project, user, payload);

        String rootId = previousDeliverable.getParentDeliverableId() != null
            ? previousDeliverable.getParentDeliverableId()
            : previousDeliverable.getId();
        int nextVersion = deliverableRepository.findTopByIdOrParentDeliverableIdOrderByVersionDesc(rootId, rootId)
            .map(d -> (d.getVersion() != null ? d.getVersion() : 1) + 1)
            .orElse(2);

        boolean isOwnerReady = "READY_FOR_OWNER".equals(payload.get("reviewStatus"));
        String workspaceId = project.getWorkspaceId() != null ? project.getWorkspaceId() : user.getWorkspaceId();

        Asset asset = Asset.builder()
            .projectId(project.getId())
            .workspaceId(workspaceId)
            .serviceRequestId(previousDeliverable.getServiceRequestId())
            .uploadedBy(user.getId())
            .storageKey(confirmed.storageKey())
            .originalName(confirmed.originalName())
            .mimeType(confirmed.mimeType())
            .size(confirmed.actualSize())
            .category(isTruthy(payload.get("isFinal")) ? "FINAL_DELIVERABLE" : "PREVIEW")
            .visibility(isOwnerReady ? "OWNER_VISIBLE" : "INTERNAL")
            .version(nextVersion)
            .build();
        Asset savedAsset = assetRepository.save(asset);

        if (imageProcessingService.isImageAsset(confirmed.mimeType(), confirmed.originalName())
            && confirmed.actualSize() <= 25L * 1024 * 1024) {
            try {
                imageProcessingService.ensureVariantsForAsset(savedAsset, project.getProjectCode());
            } catch (Exception ignored) {}
        }

        String hostedTourUrl = payload.containsKey("hostedTourUrl") && payload.get("hostedTourUrl") != null
            ? String.valueOf(payload.get("hostedTourUrl")).trim()
            : (previousDeliverable.getHostedTourUrl() != null ? previousDeliverable.getHostedTourUrl() : "");
        String originalAssetId = ObjectIdValidator.isValid(strVal(payload.get("originalAssetId")))
            ? strVal(payload.get("originalAssetId"))
            : previousDeliverable.getOriginalAssetId();

        Deliverable deliverable = Deliverable.builder()
            .projectId(project.getId())
            .workspaceId(workspaceId)
            .serviceRequestId(previousDeliverable.getServiceRequestId())
            .assetId(savedAsset.getId())
            .deliverableType(previousDeliverable.getDeliverableType())
            .version(nextVersion)
            .parentDeliverableId(rootId)
            .title(nonBlankOr(strVal(payload.get("title")), previousDeliverable.getTitle()).trim())
            .notes(strVal(payload.get("notes")) != null ? strVal(payload.get("notes")) : "")
            .hostedTourUrl(hostedTourUrl)
            .originalAssetId(originalAssetId)
            .metadata(parseMetadataObj(payload.get("metadata"), previousDeliverable.getMetadata()))
            .uploadedBy(user.getId())
            .reviewStatus(isOwnerReady ? "READY_FOR_OWNER" : "PENDING_INTERNAL_REVIEW")
            .build();
        Deliverable savedDeliverable = deliverableRepository.save(deliverable);

        emitAndNotifyNewDeliverable(project, savedDeliverable, user, workspaceId, isOwnerReady, true, nextVersion, true);
        return populateHelper.populateDeliverables(List.of(savedDeliverable)).get(0);
    }

    @Override
    public Map<String, Object> updateDeliverableStatus(User user, String deliverableId, String reviewStatus, String notes) {
        String validId = ObjectIdValidator.requireValid(deliverableId, "Invalid deliverable ID format");
        Deliverable deliverable = deliverableRepository.findById(validId)
            .orElseThrow(() -> new ResourceNotFoundException("Deliverable not found"));

        Project project = verifyProjectAccess(user, deliverable.getProjectId(), AccessMode.MANAGE);

        if (!VALID_REVIEW_STATUSES.contains(reviewStatus)) {
            throw new BadRequestException("Invalid review status '" + reviewStatus + "'");
        }

        String previousStatus = deliverable.getReviewStatus();
        deliverable.setReviewStatus(reviewStatus);
        if (notes != null && !notes.isBlank()) {
            deliverable.setNotes(notes);
        }

        if ("READY_FOR_OWNER".equals(reviewStatus) || "APPROVED".equals(reviewStatus)) {
            if (deliverable.getAssetId() != null) {
                assetRepository.findById(deliverable.getAssetId()).ifPresent(a -> {
                    a.setVisibility("OWNER_VISIBLE");
                    assetRepository.save(a);
                });
            }

            notificationService.createNotification(
                project.getOwnerId(),
                "DELIVERABLE_UPLOADED",
                "Deliverable Released for Review: " + deliverable.getTitle(),
                "Version " + deliverable.getVersion() + " has been reviewed by the Project Manager and is ready in your portal.",
                project.getId()
            );

            if ((ProjectStatuses.IN_PROGRESS.equals(project.getStatus()) || ProjectStatuses.INTERNAL_REVIEW.equals(project.getStatus()))
                && ProjectStatuses.isValidTransition(project.getStatus(), ProjectStatuses.OWNER_REVIEW)) {
                project.setStatus(ProjectStatuses.OWNER_REVIEW);
                projectRepository.save(project);
            }
        }

        Deliverable saved = deliverableRepository.save(deliverable);
        String workspaceId = project.getWorkspaceId() != null ? project.getWorkspaceId() : user.getWorkspaceId();
        activityLogRepository.save(ActivityLog.builder()
            .actorId(user.getId())
            .projectId(project.getId())
            .workspaceId(workspaceId)
            .action("DELIVERABLE_STATUS_UPDATED")
            .entityType("DELIVERABLE")
            .entityId(saved.getId())
            .metadata(Map.of(
                "from", previousStatus != null ? previousStatus : "",
                "to", reviewStatus,
                "version", saved.getVersion() != null ? saved.getVersion() : 1
            ))
            .build());

        return populateHelper.populateDeliverables(List.of(saved)).get(0);
    }

    @Override
    public DeliverableStreamResult getDeliverableStreamDetails(User user, String deliverableId, boolean isPreview, String variantRaw) {
        String validId = ObjectIdValidator.requireValid(deliverableId, "Invalid deliverable ID format");
        Deliverable deliverable = deliverableRepository.findById(validId)
            .orElseThrow(() -> new ResourceNotFoundException("Deliverable asset not found"));

        if (deliverable.getAssetId() == null) {
            throw new ResourceNotFoundException("Deliverable asset not found");
        }
        Asset asset = assetRepository.findById(deliverable.getAssetId())
            .orElseThrow(() -> new ResourceNotFoundException("Deliverable asset not found"));

        Project project = verifyProjectAccess(user, deliverable.getProjectId(), AccessMode.VIEW);

        if (Roles.FIRM_OWNER.equals(user.getRole()) && "PENDING_INTERNAL_REVIEW".equals(deliverable.getReviewStatus())) {
            throw new ForbiddenException("Access denied: Deliverable file is currently in internal quality review");
        }

        String variant = variantRaw != null ? variantRaw.trim().toLowerCase() : "";
        boolean isStaff = List.of(Roles.ADMIN, Roles.PROJECT_MANAGER, Roles.VISUALIZATION_ARTIST).contains(user.getRole());
        boolean isApproved = "APPROVED".equals(deliverable.getReviewStatus());

        String targetKey = asset.getStorageKey();
        String targetMime = asset.getMimeType();
        String targetName = asset.getOriginalName();
        Long targetSize = asset.getSize();

        boolean isImage = imageProcessingService.isImageAsset(asset.getMimeType(), asset.getOriginalName());
        boolean shouldThumb = isPreview && "thumb".equals(variant) && isImage;
        boolean shouldWatermark = isImage
            && !"PANORAMA_360".equals(deliverable.getDeliverableType())
            && !shouldThumb
            && ("watermark".equals(variant)
                || (isPreview && !("clean".equals(variant) && (isStaff || isApproved)) && !isApproved)
                || (!isPreview && Roles.FIRM_OWNER.equals(user.getRole()) && !isApproved));

        if (shouldThumb || shouldWatermark) {
            ImageProcessingService.VariantsResult variants = imageProcessingService.ensureVariantsForAsset(
                asset,
                project.getProjectCode() != null ? project.getProjectCode() : ""
            );
            if (shouldThumb && variants != null && variants.thumbnailStorageKey() != null && !variants.thumbnailStorageKey().isBlank()) {
                targetKey = variants.thumbnailStorageKey();
                targetMime = variants.thumbnailMimeType() != null && !variants.thumbnailMimeType().isBlank()
                    ? variants.thumbnailMimeType()
                    : "image/jpeg";
                targetName = "thumb_" + asset.getOriginalName();
                targetSize = null;
            } else if (shouldWatermark && variants != null && variants.watermarkedStorageKey() != null && !variants.watermarkedStorageKey().isBlank()) {
                targetKey = variants.watermarkedStorageKey();
                targetMime = variants.watermarkedMimeType() != null && !variants.watermarkedMimeType().isBlank()
                    ? variants.watermarkedMimeType()
                    : asset.getMimeType();
                targetName = "preview_" + asset.getOriginalName();
                targetSize = null;
            }
        }

        StorageService.ResolvedDownload resolved = storageService.resolveDownloadOrStream(
            targetKey,
            targetName,
            isPreview ? "inline" : "attachment",
            targetMime,
            "Underlying deliverable file is missing from storage"
        );

        Long finalSize = resolved.size() != null ? resolved.size() : targetSize;
        return new DeliverableStreamResult(
            resolved,
            targetMime,
            targetName,
            finalSize,
            deliverable.getVersion(),
            deliverable.getTitle()
        );
    }

    private record ConfirmedFile(String storageKey, String originalName, String mimeType, long actualSize) {}

    private ConfirmedFile verifyAndValidateConfirmedFile(Project project, User user, Map<String, Object> payload) {
        String storageKey = strVal(payload.get("storageKey"));
        String originalName = strVal(payload.get("originalName"));
        String mimeType = strVal(payload.get("mimeType"));
        Long size = payload.get("size") instanceof Number n ? n.longValue() : null;

        String expectedPrefix = "projects/" + project.getId() + "/";
        if (storageKey == null || !storageKey.startsWith(expectedPrefix)) {
            throw new BadRequestException("Invalid storageKey for this project");
        }
        storageService.getFilePath(storageKey);

        FileValidationUtil.ValidatedMetadata validated = FileValidationUtil.validateUploadMetadata(
            originalName,
            mimeType,
            size,
            appProperties.getUpload().getMaxSizeMb()
        );

        StorageService.HeadResult head = storageService.headObject(storageKey);
        if (!head.exists()) {
            throw new ResourceNotFoundException("Uploaded deliverable file not found in object storage");
        }

        try {
            byte[] headerBuf = storageService.readRangeBuffer(storageKey, 0, 63);
            FileValidationUtil.validateFileHeaderBuffer(headerBuf, validated.ext());
        } catch (Exception ex) {
            storageService.deleteFile(storageKey);
            if (ex instanceof RuntimeException re) {
                throw re;
            }
            throw new BadRequestException("Failed to validate uploaded deliverable file header");
        }

        long actualSize = head.contentLength() != null ? head.contentLength() : validated.size();
        String workspaceId = project.getWorkspaceId() != null ? project.getWorkspaceId() : user.getWorkspaceId();
        workspaceAccessHelper.assertWorkspacePlanQuota(workspaceId, "storage", actualSize);

        return new ConfirmedFile(storageKey, originalName, validated.mimeType(), actualSize);
    }

    private void emitAndNotifyNewDeliverable(
        Project project,
        Deliverable deliverable,
        User user,
        String workspaceId,
        boolean isOwnerReady,
        boolean isNewVersion,
        int version,
        boolean directUpload
    ) {
        realtimeService.emitToProject(project.getId(), "deliverable", Map.of(
            "deliverableId", deliverable.getId(),
            "version", version
        ));

        if (isOwnerReady) {
            notificationService.createNotification(
                project.getOwnerId(),
                "DELIVERABLE_UPLOADED",
                isNewVersion
                    ? "New Version Ready: " + deliverable.getTitle() + " (v" + version + ")"
                    : "Deliverable Ready for Review: " + deliverable.getTitle(),
                isNewVersion
                    ? "Version " + version + " has been uploaded for your review."
                    : "A new " + deliverable.getDeliverableType().replace("_", " ") + " (v1) has been uploaded for your review.",
                project.getId()
            );

            boolean canTransition = isNewVersion
                ? List.of(ProjectStatuses.IN_PROGRESS, ProjectStatuses.INTERNAL_REVIEW, ProjectStatuses.REVISION_REQUESTED).contains(project.getStatus())
                : List.of(ProjectStatuses.IN_PROGRESS, ProjectStatuses.INTERNAL_REVIEW).contains(project.getStatus());
            if (canTransition && ProjectStatuses.isValidTransition(project.getStatus(), ProjectStatuses.OWNER_REVIEW)) {
                project.setStatus(ProjectStatuses.OWNER_REVIEW);
                projectRepository.save(project);
            }
        } else {
            notificationService.notifyStaff(
                "DELIVERABLE_UPLOADED",
                isNewVersion
                    ? "Draft v" + version + " Uploaded: " + deliverable.getTitle()
                    : "Draft Uploaded: " + deliverable.getTitle(),
                isNewVersion
                    ? "Artist uploaded iteration v" + version + " for internal review."
                    : "Artist uploaded v1 for internal review on project " + project.getProjectCode() + ".",
                project.getId(),
                workspaceId
            );
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("title", deliverable.getTitle());
        meta.put("version", version);
        if (!isNewVersion) {
            meta.put("deliverableType", deliverable.getDeliverableType());
        }
        meta.put("reviewStatus", deliverable.getReviewStatus());
        if (directUpload) {
            meta.put("directUpload", true);
        }

        activityLogRepository.save(ActivityLog.builder()
            .actorId(user.getId())
            .projectId(project.getId())
            .workspaceId(workspaceId)
            .action(isNewVersion ? "DELIVERABLE_VERSION_UPLOADED" : "DELIVERABLE_UPLOADED")
            .entityType("DELIVERABLE")
            .entityId(deliverable.getId())
            .metadata(meta)
            .build());
    }

    private String nonBlankOr(String candidate, String fallback) {
        return (candidate != null && !candidate.isBlank()) ? candidate : (fallback != null ? fallback : "");
    }

    private String strVal(Object val) {
        return val != null ? String.valueOf(val) : null;
    }

    private boolean isTruthy(Object val) {
        return Boolean.TRUE.equals(val) || "true".equalsIgnoreCase(String.valueOf(val));
    }

    private Map<String, Object> parseMetadataMap(String raw, Map<String, Object> fallback) {
        if (raw == null || raw.isBlank()) return fallback != null ? new HashMap<>(fallback) : new HashMap<>();
        try {
            return MAPPER.readValue(raw, new TypeReference<>() {});
        } catch (Exception e) {
            return fallback != null ? new HashMap<>(fallback) : new HashMap<>();
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseMetadataObj(Object raw, Map<String, Object> fallback) {
        if (raw == null) return fallback != null ? new HashMap<>(fallback) : new HashMap<>();
        if (raw instanceof Map<?, ?> map) {
            return new HashMap<>((Map<String, Object>) map);
        }
        return parseMetadataMap(String.valueOf(raw), fallback);
    }
}
