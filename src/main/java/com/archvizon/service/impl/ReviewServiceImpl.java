package com.archvizon.service.impl;

import com.archvizon.config.AppProperties;
import com.archvizon.constant.ProjectStatuses;
import com.archvizon.constant.Roles;
import com.archvizon.entity.*;
import com.archvizon.exception.BadRequestException;
import com.archvizon.exception.ForbiddenException;
import com.archvizon.exception.ResourceNotFoundException;
import com.archvizon.repository.*;
import com.archvizon.service.interfaces.*;
import com.archvizon.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
@RequiredArgsConstructor
public class ReviewServiceImpl implements ReviewService {

    private static final List<String> PORTAL_ACTIVITY_ACTIONS = List.of(
        "PROJECT_SUBMITTED",
        "DELIVERABLE_UPLOADED",
        "DELIVERABLE_VERSION_UPLOADED",
        "DELIVERABLE_STATUS_UPDATED",
        "REVISION_REQUESTED",
        "REVISION_ASSESSED",
        "REVISION_RESPONDED",
        "CHANGE_ORDER_CREATED",
        "CHANGE_ORDER_APPROVED",
        "CHANGE_ORDER_REJECTED",
        "AGREEMENT_LOCKED",
        "AGREEMENT_ACCEPTED",
        "DELIVERABLE_APPROVED",
        "PROJECT_COMPLETED"
    );

    private final ProjectRepository projectRepository;
    private final WorkspaceRepository workspaceRepository;
    private final UserRepository userRepository;
    private final DeliverableRepository deliverableRepository;
    private final AssetRepository assetRepository;
    private final RevisionRequestRepository revisionRequestRepository;
    private final ChangeOrderRepository changeOrderRepository;
    private final CommentRepository commentRepository;
    private final AssignmentRepository assignmentRepository;
    private final ActivityLogRepository activityLogRepository;
    private final StorageService storageService;
    private final ImageProcessingService imageProcessingService;
    private final NotificationService notificationService;
    private final EmailService emailService;
    private final RealtimeService realtimeService;
    private final InvoiceService invoiceService;
    private final RevisionHelper revisionHelper;
    private final PopulateHelper populateHelper;
    private final AppProperties appProperties;

    @Override
    public Project getAuthorizedProjectByToken(String token) {
        if (token == null || token.isBlank()) {
            throw new BadRequestException("Review link token is required");
        }
        Project project = projectRepository.findByReviewTokenAndReviewLinkEnabledTrue(token.trim())
            .orElseThrow(() -> new ResourceNotFoundException("This private client review link is invalid or has been revoked"));

        if (project.getWorkspaceId() != null) {
            Workspace workspace = workspaceRepository.findById(project.getWorkspaceId()).orElse(null);
            if (workspace != null && "SUSPENDED".equals(workspace.getStatus())) {
                throw new ForbiddenException("Studio workspace is currently suspended. Please contact support.");
            }
        }
        return project;
    }

    @Override
    public Map<String, Object> getReviewPortalData(String token) {
        Project project = getAuthorizedProjectByToken(token);

        Workspace workspaceEntity = project.getWorkspaceId() != null
            ? workspaceRepository.findById(project.getWorkspaceId()).orElse(null)
            : null;
        User ownerUser = project.getOwnerId() != null
            ? userRepository.findById(project.getOwnerId()).orElse(null)
            : null;

        List<Deliverable> deliverables = deliverableRepository
            .findByProjectIdAndReviewStatusNotOrderByVersionDescCreatedAtDesc(project.getId(), "PENDING_INTERNAL_REVIEW");
        List<RevisionRequest> revisions = revisionRequestRepository.findByProjectIdOrderByCreatedAtDesc(project.getId());
        List<ChangeOrder> changeOrders = changeOrderRepository.findByProjectIdOrderByCreatedAtDesc(project.getId());
        List<Comment> comments = commentRepository.findByProjectIdAndIsInternalFalseOrderByCreatedAtAsc(project.getId());
        List<ActivityLog> recentActivity = activityLogRepository.findByProjectIdAndActionInOrderByTimestampDesc(
            project.getId(), PORTAL_ACTIVITY_ACTIONS, PageRequest.of(0, 30)
        );

        Map<String, Object> commercialSummary = CommercialSummaryHelper.computeCommercialSummary(project, revisions, changeOrders);

        // Batch-fetch referenced assets & users for safe DTO projection without exposing storageKey or emails
        Set<String> assetIds = new HashSet<>();
        Set<String> userIds = new HashSet<>();
        Map<String, Deliverable> deliverableById = new HashMap<>();
        for (Deliverable d : deliverables) {
            deliverableById.put(d.getId(), d);
            if (d.getAssetId() != null) assetIds.add(d.getAssetId());
            if (d.getApprovedBy() != null) userIds.add(d.getApprovedBy());
        }
        for (RevisionRequest r : revisions) {
            if (r.getRequestedBy() != null) userIds.add(r.getRequestedBy());
            if (r.getResponse() != null && r.getResponse().getRespondedBy() != null) {
                userIds.add(r.getResponse().getRespondedBy());
            }
        }

        Map<String, Asset> assetMap = new HashMap<>();
        if (!assetIds.isEmpty()) {
            assetRepository.findAllById(assetIds).forEach(a -> assetMap.put(a.getId(), a));
        }
        Map<String, User> userMap = new HashMap<>();
        if (!userIds.isEmpty()) {
            userRepository.findAllById(userIds).forEach(u -> userMap.put(u.getId(), u));
        }

        List<Map<String, Object>> safeDeliverables = deliverables.stream().map(d -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("_id", d.getId());
            m.put("id", d.getId());
            m.put("projectId", d.getProjectId());
            m.put("deliverableType", d.getDeliverableType());
            m.put("version", d.getVersion());
            m.put("parentDeliverableId", d.getParentDeliverableId());
            m.put("title", d.getTitle());
            m.put("notes", d.getNotes());
            m.put("hostedTourUrl", d.getHostedTourUrl() != null ? d.getHostedTourUrl() : "");
            m.put("originalAssetId", d.getOriginalAssetId());
            m.put("metadata", d.getMetadata() != null ? d.getMetadata() : Map.of());
            m.put("reviewStatus", d.getReviewStatus());
            User approver = d.getApprovedBy() != null ? userMap.get(d.getApprovedBy()) : null;
            m.put("approvedBy", approver != null ? Map.of("name", approver.getName()) : null);
            m.put("approvedByName", d.getApprovedByName() != null ? d.getApprovedByName() : "");
            m.put("approvedAt", d.getApprovedAt());
            m.put("createdAt", d.getCreatedAt());

            Asset asset = d.getAssetId() != null ? assetMap.get(d.getAssetId()) : null;
            if (asset != null) {
                Map<String, Object> safeAsset = new LinkedHashMap<>();
                safeAsset.put("_id", asset.getId());
                safeAsset.put("id", asset.getId());
                safeAsset.put("originalName", asset.getOriginalName());
                safeAsset.put("mimeType", asset.getMimeType());
                safeAsset.put("size", asset.getSize());
                safeAsset.put("category", asset.getCategory());
                safeAsset.put("version", asset.getVersion());
                m.put("asset", safeAsset);
            } else {
                m.put("asset", null);
            }
            return m;
        }).toList();

        List<Map<String, Object>> safeRevisions = revisions.stream().map(r -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("_id", r.getId());
            m.put("id", r.getId());
            Deliverable dRef = r.getDeliverableId() != null ? deliverableById.get(r.getDeliverableId()) : null;
            if (dRef != null) {
                m.put("deliverableId", populateHelper.deliverableSummary(dRef));
            } else {
                m.put("deliverableId", r.getDeliverableId());
            }
            m.put("description", r.getDescription());
            m.put("pin", r.getPin());
            m.put("pinNumber", r.getPinNumber());
            m.put("assessment", r.getAssessment() != null ? r.getAssessment() : "PENDING");
            m.put("additionalCost", r.getAdditionalCost() != null ? r.getAdditionalCost() : 0.0);
            m.put("deadlineImpactDays", r.getDeadlineImpactDays() != null ? r.getDeadlineImpactDays() : 0);
            m.put("assessmentReason", r.getAssessmentReason() != null ? r.getAssessmentReason() : "");
            m.put("changeOrderId", r.getChangeOrderId());
            m.put("status", r.getStatus());

            String requesterName = (r.getRequestedByName() != null && !r.getRequestedByName().isBlank())
                ? r.getRequestedByName()
                : (r.getRequestedBy() != null && userMap.containsKey(r.getRequestedBy())
                    ? userMap.get(r.getRequestedBy()).getName()
                    : "Client");
            m.put("requestedByName", requesterName);
            m.put("attachmentAssetId", r.getAttachmentAssetId());
            m.put("attachmentName", r.getAttachmentName() != null ? r.getAttachmentName() : "");

            if (r.getResponse() != null && r.getResponse().getMessage() != null && !r.getResponse().getMessage().isBlank()) {
                User respUser = r.getResponse().getRespondedBy() != null ? userMap.get(r.getResponse().getRespondedBy()) : null;
                Map<String, Object> respMap = new LinkedHashMap<>();
                respMap.put("message", r.getResponse().getMessage());
                respMap.put("respondedByName", respUser != null ? respUser.getName() : "Studio Team");
                respMap.put("respondedAt", r.getResponse().getRespondedAt());
                m.put("response", respMap);
            } else {
                m.put("response", null);
            }
            m.put("createdAt", r.getCreatedAt());
            return m;
        }).toList();

        Map<String, Object> safeWorkspace = null;
        if (workspaceEntity != null) {
            safeWorkspace = new LinkedHashMap<>();
            safeWorkspace.put("name", workspaceEntity.getName());
            safeWorkspace.put("slug", workspaceEntity.getSlug());
            safeWorkspace.put("branding", workspaceEntity.getBranding() != null ? workspaceEntity.getBranding() : Map.of());
        }

        String ownerName = ownerUser != null && ownerUser.getName() != null
            ? ownerUser.getName()
            : (project.getAgreement() != null && project.getAgreement().getClientName() != null
                && !project.getAgreement().getClientName().isBlank()
                ? project.getAgreement().getClientName()
                : "Client");

        Map<String, Object> safeProject = new LinkedHashMap<>();
        safeProject.put("_id", project.getId());
        safeProject.put("id", project.getId());
        safeProject.put("projectCode", project.getProjectCode());
        safeProject.put("name", project.getName());
        safeProject.put("description", project.getDescription());
        safeProject.put("propertyType", project.getPropertyType());
        safeProject.put("location", project.getLocation());
        safeProject.put("status", project.getStatus());
        safeProject.put("deadline", project.getDeadline());
        safeProject.put("agreement", project.getAgreement() != null ? project.getAgreement() : new Project.Agreement());
        safeProject.put("ownerName", ownerName);

        List<Map<String, Object>> safeActivity = recentActivity.stream().map(a -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("_id", a.getId());
            m.put("action", a.getAction());
            m.put("actorName", a.getActorName());
            m.put("entityType", a.getEntityType());
            m.put("metadata", a.getMetadata());
            m.put("timestamp", a.getTimestamp());
            return m;
        }).toList();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("workspace", safeWorkspace);
        result.put("project", safeProject);
        result.put("commercialSummary", commercialSummary);
        result.put("deliverables", safeDeliverables);
        result.put("revisions", safeRevisions);
        result.put("changeOrders", populateHelper.populateChangeOrders(changeOrders));
        result.put("comments", populateHelper.populateComments(comments));
        result.put("recentActivity", safeActivity);
        return result;
    }

    @Override
    public DeliverableService.DeliverableStreamResult getReviewDeliverableStream(
        String token,
        String deliverableId,
        boolean isPreview,
        String variantRaw
    ) {
        Project project = getAuthorizedProjectByToken(token);
        String validDeliverableId = ObjectIdValidator.requireValid(deliverableId, "Invalid deliverable ID format");

        Deliverable deliverable = deliverableRepository.findByIdAndProjectIdAndReviewStatusNot(
                validDeliverableId, project.getId(), "PENDING_INTERNAL_REVIEW")
            .orElseThrow(() -> new ResourceNotFoundException("Deliverable not found or not released for client review"));

        if (deliverable.getAssetId() == null) {
            throw new ResourceNotFoundException("Deliverable not found or not released for client review");
        }
        Asset asset = assetRepository.findById(deliverable.getAssetId())
            .orElseThrow(() -> new ResourceNotFoundException("Deliverable not found or not released for client review"));

        String variant = variantRaw != null ? variantRaw.trim().toLowerCase() : "";
        boolean isApproved = "APPROVED".equals(deliverable.getReviewStatus());
        boolean isImage = imageProcessingService.isImageAsset(asset.getMimeType(), asset.getOriginalName());

        String targetKey = asset.getStorageKey();
        String targetMime = asset.getMimeType();
        String targetName = asset.getOriginalName();
        Long targetSize = asset.getSize();

        boolean shouldThumb = isPreview && "thumb".equals(variant) && isImage;
        boolean shouldWatermark = isImage
            && !"PANORAMA_360".equals(deliverable.getDeliverableType())
            && !shouldThumb
            && ("watermark".equals(variant) || !isApproved);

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
            "Deliverable file is missing from storage"
        );
        Long finalSize = resolved.size() != null ? resolved.size() : targetSize;

        return new DeliverableService.DeliverableStreamResult(
            resolved, targetMime, targetName, finalSize, deliverable.getVersion(), deliverable.getTitle()
        );
    }

    @Override
    public DeliverableService.DeliverableStreamResult getOriginalAssetStream(String token, String deliverableId) {
        Project project = getAuthorizedProjectByToken(token);
        String validDeliverableId = ObjectIdValidator.requireValid(deliverableId, "Invalid deliverable ID format");

        Deliverable deliverable = deliverableRepository.findByIdAndProjectIdAndReviewStatusNot(
                validDeliverableId, project.getId(), "PENDING_INTERNAL_REVIEW")
            .orElseThrow(() -> new ResourceNotFoundException("Original source image not found for this staged deliverable"));

        if (deliverable.getOriginalAssetId() == null) {
            throw new ResourceNotFoundException("Original source image not found for this staged deliverable");
        }
        Asset asset = assetRepository.findById(deliverable.getOriginalAssetId())
            .orElseThrow(() -> new ResourceNotFoundException("Original source image not found for this staged deliverable"));

        StorageService.ResolvedDownload resolved = storageService.resolveDownloadOrStream(
            asset.getStorageKey(),
            asset.getOriginalName(),
            "inline",
            asset.getMimeType(),
            "Original source image is missing from storage"
        );
        Long finalSize = resolved.size() != null ? resolved.size() : asset.getSize();
        return new DeliverableService.DeliverableStreamResult(
            resolved, asset.getMimeType(), asset.getOriginalName(), finalSize, deliverable.getVersion(), deliverable.getTitle()
        );
    }

    @Override
    public DeliverableService.DeliverableStreamResult getRevisionAttachmentStream(String token, String revisionId) {
        Project project = getAuthorizedProjectByToken(token);
        String validRevisionId = ObjectIdValidator.requireValid(revisionId, "Invalid revision ID format");

        RevisionRequest revision = revisionRequestRepository.findById(validRevisionId)
            .filter(r -> project.getId().equals(r.getProjectId()))
            .orElseThrow(() -> new ResourceNotFoundException("Revision attachment not found"));

        if (revision.getAttachmentAssetId() == null) {
            throw new ResourceNotFoundException("Revision attachment not found");
        }
        Asset asset = assetRepository.findById(revision.getAttachmentAssetId())
            .orElseThrow(() -> new ResourceNotFoundException("Revision attachment not found"));

        StorageService.ResolvedDownload resolved = storageService.resolveDownloadOrStream(
            asset.getStorageKey(),
            asset.getOriginalName(),
            "inline",
            asset.getMimeType(),
            "Attachment file is missing from storage"
        );
        Long finalSize = resolved.size() != null ? resolved.size() : asset.getSize();
        return new DeliverableService.DeliverableStreamResult(
            resolved, asset.getMimeType(), asset.getOriginalName(), finalSize, 1, asset.getOriginalName()
        );
    }

    @Override
    public Map<String, Object> submitRevisionViaToken(
        String token,
        String deliverableId,
        Map<String, Object> body,
        MultipartFile file
    ) throws IOException {
        Project project = getAuthorizedProjectByToken(token);
        String validDeliverableId = ObjectIdValidator.requireValid(deliverableId, "Invalid deliverable ID format");

        String description = body != null && body.get("description") != null ? String.valueOf(body.get("description")) : null;
        if (description == null || description.isBlank()) {
            throw new BadRequestException("Revision description explaining required changes is required");
        }
        String trimmedDesc = description.trim();

        Object rawPin = body != null ? body.get("pin") : null;
        if (rawPin == null && body != null && body.get("pinX") != null && body.get("pinY") != null) {
            Map<String, Object> pinMap = new LinkedHashMap<>();
            pinMap.put("x", body.get("pinX"));
            pinMap.put("y", body.get("pinY"));
            pinMap.put("locationLabel", body.getOrDefault("locationLabel", ""));
            rawPin = pinMap;
        }

        Deliverable deliverable = deliverableRepository.findByIdAndProjectIdAndReviewStatusNot(
                validDeliverableId, project.getId(), "PENDING_INTERNAL_REVIEW")
            .orElseThrow(() -> new ResourceNotFoundException("Deliverable not found or not available for client review"));

        if ("APPROVED".equals(deliverable.getReviewStatus())) {
            throw new BadRequestException("This deliverable has already been approved and cannot receive new revisions");
        }

        RevisionHelper.PinResolution pinRes = revisionHelper.resolveRevisionPin(deliverable.getId(), rawPin);

        String defaultClientName = project.getAgreement() != null && project.getAgreement().getClientName() != null
            && !project.getAgreement().getClientName().isBlank()
            ? project.getAgreement().getClientName()
            : "Client Reviewer";
        String clientName = body != null && body.get("clientName") != null && !String.valueOf(body.get("clientName")).isBlank()
            ? String.valueOf(body.get("clientName")).trim()
            : defaultClientName;
        String clientEmail = body != null && body.get("clientEmail") != null ? String.valueOf(body.get("clientEmail")).trim() : "";

        String attachmentAssetId = null;
        String attachmentName = "";
        if (file != null && !file.isEmpty()) {
            FileValidationUtil.validateMultipartFile(file, appProperties.getUpload().getMaxSizeMb());
            String storageKey = storageService.storeProjectFile(project.getId(), file);
            Asset asset = assetRepository.save(Asset.builder()
                .projectId(project.getId())
                .workspaceId(project.getWorkspaceId())
                .uploadedBy(project.getOwnerId())
                .storageKey(storageKey)
                .originalName(file.getOriginalFilename())
                .mimeType(file.getContentType())
                .size(file.getSize())
                .category("REFERENCE_IMAGE")
                .visibility("OWNER_VISIBLE")
                .version(1)
                .build());
            attachmentAssetId = asset.getId();
            attachmentName = file.getOriginalFilename() != null ? file.getOriginalFilename() : "";
        }

        RevisionHelper.RoundLimitResult limitResult = revisionHelper.evaluateRevisionRoundLimit(project, deliverable.getId());

        RevisionRequest revision = revisionRequestRepository.save(RevisionRequest.builder()
            .deliverableId(deliverable.getId())
            .projectId(project.getId())
            .workspaceId(project.getWorkspaceId())
            .requestedBy(null)
            .requestedByName(clientName)
            .requestedByEmail(clientEmail)
            .attachmentAssetId(attachmentAssetId)
            .attachmentName(attachmentName)
            .description(trimmedDesc)
            .pin(pinRes.normalizedPin() != null ? pinRes.normalizedPin() : new RevisionRequest.Pin())
            .pinNumber(pinRes.pinNumber())
            .assessment(limitResult.assessment())
            .additionalCost(limitResult.additionalCost())
            .assessmentReason(limitResult.assessmentReason())
            .exceededIncludedRounds(limitResult.exceededIncludedRounds())
            .status("OPEN")
            .build());

        realtimeService.emitToProject(project.getId(), "revision", Map.of(
            "revisionId", revision.getId(),
            "deliverableId", deliverable.getId()
        ));

        deliverable.setReviewStatus("REVISION_REQUESTED");
        deliverableRepository.save(deliverable);

        if (ProjectStatuses.OWNER_REVIEW.equals(project.getStatus())
            && ProjectStatuses.isValidTransition(project.getStatus(), ProjectStatuses.REVISION_REQUESTED)) {
            project.setStatus(ProjectStatuses.REVISION_REQUESTED);
            projectRepository.save(project);
        }

        notificationService.notifyStaff(
            "REVISION_REQUESTED",
            "Client Revision (PM Review Needed): " + project.getName(),
            clientName + " submitted a revision request via the client review portal on "
                + deliverable.getTitle() + " (v" + deliverable.getVersion() + ").",
            project.getId(),
            project.getWorkspaceId()
        );

        if (emailService.isConfigured()) {
            try {
                List<User> staff = project.getWorkspaceId() != null
                    ? userRepository.findByRoleInAndAccountStatusAndWorkspaceId(
                        List.of(Roles.PROJECT_MANAGER, Roles.ADMIN), "ACTIVE", project.getWorkspaceId())
                    : userRepository.findByRoleInAndAccountStatus(
                        List.of(Roles.PROJECT_MANAGER, Roles.ADMIN), "ACTIVE");
                String pinLabel = pinRes.normalizedPin() != null ? pinRes.normalizedPin().getLocationLabel() : "";
                for (User member : staff) {
                    if (member.getEmail() != null && !member.getEmail().isBlank()) {
                        emailService.sendRevisionSubmittedToPmEmail(
                            member.getEmail(),
                            member.getName(),
                            clientName,
                            clientEmail,
                            project.getName(),
                            project.getProjectCode(),
                            deliverable.getTitle(),
                            deliverable.getVersion() != null ? deliverable.getVersion() : 1,
                            trimmedDesc,
                            pinLabel,
                            true
                        );
                    }
                }
            } catch (Exception ignored) {}
        }

        Map<String, Object> logMeta = new LinkedHashMap<>();
        logMeta.put("viaReviewLink", true);
        logMeta.put("clientEmail", clientEmail);
        logMeta.put("attachmentName", attachmentName);
        logMeta.put("deliverableId", deliverable.getId());
        logMeta.put("deliverableTitle", deliverable.getTitle());
        logMeta.put("version", deliverable.getVersion());
        logMeta.put("description", trimmedDesc);
        if (pinRes.normalizedPin() != null) {
            logMeta.put("pin", pinRes.normalizedPin());
            logMeta.put("pinNumber", pinRes.pinNumber());
        }

        activityLogRepository.save(ActivityLog.builder()
            .actorId(null)
            .actorName(clientName)
            .projectId(project.getId())
            .workspaceId(project.getWorkspaceId())
            .action("REVISION_REQUESTED")
            .entityType("REVISION")
            .entityId(revision.getId())
            .metadata(logMeta)
            .build());

        return populateHelper.populateRevisions(List.of(revision)).get(0);
    }

    @Override
    public Map<String, Object> respondToChangeOrderViaToken(String token, String changeOrderId, Map<String, Object> body) {
        Project project = getAuthorizedProjectByToken(token);
        String validId = ObjectIdValidator.requireValid(changeOrderId, "Invalid change order ID format");

        String decisionRaw = body != null && body.get("decision") != null ? String.valueOf(body.get("decision")) : null;
        String normalizedDecision = RevisionHelper.normalizeChangeOrderDecision(decisionRaw);
        if (normalizedDecision == null) {
            throw new BadRequestException("Decision must be either 'APPROVED' or 'REJECTED'");
        }

        ChangeOrder co = changeOrderRepository.findByIdAndProjectId(validId, project.getId())
            .orElseThrow(() -> new ResourceNotFoundException("Change Order not found for this project"));

        if (!"AWAITING_APPROVAL".equals(co.getStatus())) {
            throw new BadRequestException("Change Order has already been " + co.getStatus().toLowerCase());
        }

        String defaultClientName = project.getAgreement() != null && project.getAgreement().getClientName() != null
            && !project.getAgreement().getClientName().isBlank()
            ? project.getAgreement().getClientName()
            : "Client Reviewer";
        String reviewerName = body != null && body.get("clientName") != null && !String.valueOf(body.get("clientName")).isBlank()
            ? String.valueOf(body.get("clientName")).trim()
            : defaultClientName;
        String responseNotes = body != null && body.get("responseNotes") != null
            ? String.valueOf(body.get("responseNotes")).trim()
            : "";

        co.setStatus(normalizedDecision);
        co.setRespondedBy(null);
        co.setRespondedByName(reviewerName);
        co.setRespondedAt(Instant.now());
        co.setResponseNotes(responseNotes);
        ChangeOrder saved = changeOrderRepository.save(co);

        realtimeService.emitToProject(project.getId(), "change_order", Map.of(
            "changeOrderId", saved.getId(),
            "status", saved.getStatus()
        ));

        Instant previousDeadline = null;
        Instant newDeadline = null;
        boolean deadlineInitializedFromApproval = false;
        int impactDays = saved.getDeadlineImpactDays() != null ? saved.getDeadlineImpactDays() : 0;
        if ("APPROVED".equals(normalizedDecision) && impactDays > 0) {
            if (project.getDeadline() != null) {
                previousDeadline = project.getDeadline();
                newDeadline = previousDeadline.plus(impactDays, ChronoUnit.DAYS);
            } else {
                deadlineInitializedFromApproval = true;
                newDeadline = Instant.now().plus(impactDays, ChronoUnit.DAYS);
            }
            project.setDeadline(newDeadline);
            projectRepository.save(project);
        }

        notificationService.notifyStaff(
            "CHANGE_ORDER_RESPONDED",
            "Change Order " + normalizedDecision + ": " + saved.getTitle(),
            reviewerName + " marked \"" + saved.getTitle() + "\" as " + normalizedDecision + " via client review link.",
            project.getId(),
            project.getWorkspaceId()
        );

        if ("APPROVED".equals(normalizedDecision)) {
            List<Assignment> assignments = assignmentRepository.findByProjectId(project.getId());
            for (Assignment assign : assignments) {
                notificationService.createNotification(
                    assign.getAssignedTo(),
                    "CHANGE_ORDER_RESPONDED",
                    "Additional Work Approved: " + saved.getTitle(),
                    "Client approved \"" + saved.getTitle() + "\". You may now execute the approved scope changes.",
                    project.getId()
                );
            }
        }

        if (saved.getCreatedBy() != null) {
            try {
                userRepository.findById(saved.getCreatedBy()).ifPresent(creator -> {
                    if (creator.getEmail() != null && !creator.getEmail().isBlank()) {
                        emailService.sendChangeOrderDecisionEmail(
                            creator.getEmail(),
                            creator.getName(),
                            project.getName(),
                            saved.getTitle(),
                            normalizedDecision,
                            reviewerName,
                            saved.getCurrency() != null ? saved.getCurrency() : "INR",
                            saved.getRevisedProjectPrice() != null ? saved.getRevisedProjectPrice() : 0.0
                        );
                    }
                });
            } catch (Exception ignored) {}
        }

        Map<String, Object> logMeta = new LinkedHashMap<>();
        logMeta.put("viaReviewLink", true);
        logMeta.put("title", saved.getTitle());
        logMeta.put("additionalAmount", saved.getAdditionalAmount());
        logMeta.put("revisedProjectPrice", saved.getRevisedProjectPrice());
        logMeta.put("decision", normalizedDecision);
        logMeta.put("responseNotes", saved.getResponseNotes());
        if (newDeadline != null) {
            logMeta.put("previousDeadline", previousDeadline);
            logMeta.put("newDeadline", newDeadline);
            logMeta.put("deadlineImpactDays", impactDays);
            logMeta.put("deadlineInitializedFromApproval", deadlineInitializedFromApproval);
        }

        activityLogRepository.save(ActivityLog.builder()
            .actorId(null)
            .actorName(reviewerName)
            .projectId(project.getId())
            .workspaceId(project.getWorkspaceId())
            .action("APPROVED".equals(normalizedDecision) ? "CHANGE_ORDER_APPROVED" : "CHANGE_ORDER_REJECTED")
            .entityType("CHANGE_ORDER")
            .entityId(saved.getId())
            .metadata(logMeta)
            .build());

        return populateHelper.populateChangeOrders(List.of(saved)).get(0);
    }

    @Override
    public Map<String, Object> approveDeliverableViaToken(String token, String deliverableId, Map<String, Object> body) {
        Project project = getAuthorizedProjectByToken(token);
        String validId = ObjectIdValidator.requireValid(deliverableId, "Invalid deliverable ID format");

        Deliverable deliverable = deliverableRepository.findByIdAndProjectIdAndReviewStatusNot(
                validId, project.getId(), "PENDING_INTERNAL_REVIEW")
            .orElseThrow(() -> new ResourceNotFoundException("Deliverable not found or not available for client approval"));

        String defaultClientName = project.getAgreement() != null && project.getAgreement().getClientName() != null
            && !project.getAgreement().getClientName().isBlank()
            ? project.getAgreement().getClientName()
            : "Client Reviewer";
        String reviewerName = body != null && body.get("clientName") != null && !String.valueOf(body.get("clientName")).isBlank()
            ? String.valueOf(body.get("clientName")).trim()
            : defaultClientName;

        deliverable.setReviewStatus("APPROVED");
        deliverable.setApprovedBy(null);
        deliverable.setApprovedByName(reviewerName);
        deliverable.setApprovedAt(Instant.now());
        Deliverable saved = deliverableRepository.save(deliverable);

        List<Deliverable> visible = deliverableRepository
            .findByProjectIdAndReviewStatusNotOrderByCreatedAtDesc(project.getId(), "PENDING_INTERNAL_REVIEW");
        List<Deliverable> latestTracks = RevisionHelper.getLatestDeliverablePerTrack(visible);
        boolean allApproved = !latestTracks.isEmpty()
            && latestTracks.stream().allMatch(d -> "APPROVED".equals(d.getReviewStatus()));

        if (allApproved && ProjectStatuses.OWNER_REVIEW.equals(project.getStatus())
            && ProjectStatuses.isValidTransition(project.getStatus(), ProjectStatuses.APPROVED)) {
            project.setStatus(ProjectStatuses.APPROVED);
            projectRepository.save(project);
        }

        List<Assignment> assignments = assignmentRepository.findByProjectId(project.getId());
        for (Assignment assign : assignments) {
            notificationService.createNotification(
                assign.getAssignedTo(),
                "DELIVERABLE_APPROVED",
                "Deliverable Approved: " + saved.getTitle(),
                reviewerName + " approved version " + saved.getVersion() + " of " + saved.getTitle() + "!",
                project.getId()
            );
        }

        notificationService.notifyStaff(
            "DELIVERABLE_APPROVED",
            "Client Final Approval: " + project.getName(),
            reviewerName + " approved " + saved.getTitle() + " (v" + saved.getVersion() + ") via review portal.",
            project.getId(),
            project.getWorkspaceId()
        );

        activityLogRepository.save(ActivityLog.builder()
            .actorId(null)
            .actorName(reviewerName)
            .projectId(project.getId())
            .workspaceId(project.getWorkspaceId())
            .action("DELIVERABLE_APPROVED")
            .entityType("DELIVERABLE")
            .entityId(saved.getId())
            .metadata(Map.of(
                "viaReviewLink", true,
                "title", saved.getTitle(),
                "version", saved.getVersion(),
                "approvedByName", reviewerName,
                "approvedAt", saved.getApprovedAt().toString()
            ))
            .build());

        return populateHelper.populateDeliverables(List.of(saved)).get(0);
    }

    @Override
    public Project.Agreement acceptAgreementViaToken(String token, Map<String, Object> body) {
        Project project = getAuthorizedProjectByToken(token);
        String defaultClientName = project.getAgreement() != null && project.getAgreement().getClientName() != null
            && !project.getAgreement().getClientName().isBlank()
            ? project.getAgreement().getClientName()
            : "Client Reviewer";
        String reviewerName = body != null && body.get("clientName") != null && !String.valueOf(body.get("clientName")).isBlank()
            ? String.valueOf(body.get("clientName")).trim()
            : defaultClientName;

        Instant now = Instant.now();
        Project.Agreement agreement = project.getAgreement() != null ? project.getAgreement() : new Project.Agreement();
        boolean beforeAccepted = Boolean.TRUE.equals(agreement.getClientAccepted());
        Instant beforeLockedAt = agreement.getLockedAt();

        if (agreement.getAgreedAt() == null) agreement.setAgreedAt(now);
        if (agreement.getLockedAt() == null) agreement.setLockedAt(now);
        if (agreement.getLockedByName() == null || agreement.getLockedByName().isBlank()) {
            agreement.setLockedByName(reviewerName);
        }
        agreement.setClientAccepted(true);
        agreement.setClientAcceptedAt(now);
        agreement.setClientAcceptedByName(reviewerName);

        project.setAgreement(agreement);
        projectRepository.save(project);

        notificationService.notifyStaff(
            "STATUS_CHANGED",
            "Agreement Accepted: " + project.getName(),
            reviewerName + " accepted and locked the commercial agreement via the client review portal.",
            project.getId(),
            project.getWorkspaceId()
        );

        Map<String, Object> diff = new LinkedHashMap<>();
        diff.put("clientAccepted", Map.of("before", beforeAccepted, "after", true));
        Map<String, Object> lockedDiff = new LinkedHashMap<>();
        lockedDiff.put("before", beforeLockedAt);
        lockedDiff.put("after", agreement.getLockedAt());
        diff.put("lockedAt", lockedDiff);

        activityLogRepository.save(ActivityLog.builder()
            .actorId(null)
            .actorName(reviewerName)
            .projectId(project.getId())
            .workspaceId(project.getWorkspaceId())
            .action("AGREEMENT_ACCEPTED")
            .entityType("PROJECT")
            .entityId(project.getId())
            .metadata(Map.of(
                "viaReviewLink", true,
                "diff", diff,
                "clientAcceptedByName", reviewerName
            ))
            .build());

        return agreement;
    }

    @Override
    public ProjectService.InvoiceResult getReviewInvoicePdf(String token) {
        Project project = getAuthorizedProjectByToken(token);
        List<ChangeOrder> changeOrders = changeOrderRepository.findByProjectIdOrderByCreatedAtDesc(project.getId());
        Workspace workspace = project.getWorkspaceId() != null
            ? workspaceRepository.findById(project.getWorkspaceId()).orElse(null)
            : null;
        String ownerName = project.getOwnerId() != null
            ? userRepository.findById(project.getOwnerId()).map(User::getName).orElse(null)
            : null;

        byte[] buffer = invoiceService.generateProjectInvoicePdf(project, changeOrders, workspace, ownerName);
        String suffix = project.getProjectCode() != null && !project.getProjectCode().isBlank()
            ? project.getProjectCode()
            : project.getId();
        return new ProjectService.InvoiceResult(buffer, "invoice-" + suffix + ".pdf");
    }
}
