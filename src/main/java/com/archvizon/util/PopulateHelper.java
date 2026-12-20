package com.archvizon.util;

import com.archvizon.entity.*;
import com.archvizon.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class PopulateHelper {

    private final UserRepository userRepository;
    private final OrganizationRepository organizationRepository;
    private final AssetRepository assetRepository;
    private final DeliverableRepository deliverableRepository;
    private final ServiceRequestRepository serviceRequestRepository;
    private final RevisionRequestRepository revisionRequestRepository;
    private final ChangeOrderRepository changeOrderRepository;
    private final ProjectRepository projectRepository;

    public Map<String, Object> userSummary(User user, boolean includeRole, boolean includeOrg) {
        if (user == null) return null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("_id", user.getId());
        m.put("id", user.getId());
        m.put("name", user.getName());
        m.put("email", user.getEmail());
        if (includeRole) m.put("role", user.getRole());
        if (includeOrg) m.put("organization", user.getOrganization());
        return m;
    }

    public Map<String, Object> orgSummary(Organization org) {
        if (org == null) return null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("_id", org.getId());
        m.put("id", org.getId());
        m.put("name", org.getName());
        m.put("organizationType", org.getOrganizationType());
        if (org.getOwnerId() != null) m.put("ownerId", org.getOwnerId());
        return m;
    }

    public Map<String, Object> serviceRequestSummary(ServiceRequest sr) {
        if (sr == null) return null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("_id", sr.getId());
        m.put("id", sr.getId());
        m.put("serviceType", sr.getServiceType());
        m.put("status", sr.getStatus());
        return m;
    }

    public Map<String, Object> deliverableSummary(Deliverable d) {
        if (d == null) return null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("_id", d.getId());
        m.put("id", d.getId());
        m.put("title", d.getTitle());
        m.put("version", d.getVersion());
        m.put("deliverableType", d.getDeliverableType());
        return m;
    }

    public Map<String, Object> populateAsset(Asset asset, Map<String, User> userCache) {
        if (asset == null) return null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("_id", asset.getId());
        m.put("id", asset.getId());
        m.put("projectId", asset.getProjectId());
        m.put("workspaceId", asset.getWorkspaceId());
        m.put("serviceRequestId", asset.getServiceRequestId());
        m.put("uploadedBy", asset.getUploadedBy() != null ? userSummary(userCache.get(asset.getUploadedBy()), false, false) : null);
        m.put("storageKey", asset.getStorageKey());
        m.put("thumbnailStorageKey", asset.getThumbnailStorageKey());
        m.put("thumbnailMimeType", asset.getThumbnailMimeType());
        m.put("watermarkedStorageKey", asset.getWatermarkedStorageKey());
        m.put("watermarkedMimeType", asset.getWatermarkedMimeType());
        m.put("originalName", asset.getOriginalName());
        m.put("mimeType", asset.getMimeType());
        m.put("size", asset.getSize());
        m.put("category", asset.getCategory());
        m.put("version", asset.getVersion());
        m.put("visibility", asset.getVisibility());
        m.put("createdAt", asset.getCreatedAt());
        m.put("updatedAt", asset.getUpdatedAt());
        return m;
    }

    public Map<String, Object> populateDeliverable(
        Deliverable d,
        Map<String, Asset> assetCache,
        Map<String, User> userCache,
        Map<String, ServiceRequest> srCache
    ) {
        if (d == null) return null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("_id", d.getId());
        m.put("id", d.getId());
        m.put("projectId", d.getProjectId());
        m.put("workspaceId", d.getWorkspaceId());
        m.put("serviceRequestId", d.getServiceRequestId() != null ? serviceRequestSummary(srCache.get(d.getServiceRequestId())) : null);
        m.put("assetId", d.getAssetId() != null ? assetCache.get(d.getAssetId()) : null);
        m.put("originalAssetId", d.getOriginalAssetId() != null ? assetCache.get(d.getOriginalAssetId()) : null);
        m.put("deliverableType", d.getDeliverableType());
        m.put("version", d.getVersion());
        m.put("parentDeliverableId", d.getParentDeliverableId());
        m.put("title", d.getTitle());
        m.put("notes", d.getNotes());
        m.put("hostedTourUrl", d.getHostedTourUrl());
        m.put("metadata", d.getMetadata());
        m.put("uploadedBy", d.getUploadedBy() != null ? userSummary(userCache.get(d.getUploadedBy()), true, false) : null);
        m.put("reviewStatus", d.getReviewStatus());
        m.put("approvedBy", d.getApprovedBy() != null ? userSummary(userCache.get(d.getApprovedBy()), true, false) : null);
        m.put("approvedByName", d.getApprovedByName());
        m.put("approvedAt", d.getApprovedAt());
        m.put("createdAt", d.getCreatedAt());
        m.put("updatedAt", d.getUpdatedAt());
        return m;
    }

    public List<Map<String, Object>> populateDeliverables(List<Deliverable> list) {
        if (list == null || list.isEmpty()) return List.of();
        Set<String> assetIds = new HashSet<>();
        Set<String> userIds = new HashSet<>();
        Set<String> srIds = new HashSet<>();
        for (Deliverable d : list) {
            if (StringUtils.hasText(d.getAssetId())) assetIds.add(d.getAssetId());
            if (StringUtils.hasText(d.getOriginalAssetId())) assetIds.add(d.getOriginalAssetId());
            if (StringUtils.hasText(d.getUploadedBy())) userIds.add(d.getUploadedBy());
            if (StringUtils.hasText(d.getApprovedBy())) userIds.add(d.getApprovedBy());
            if (StringUtils.hasText(d.getServiceRequestId())) srIds.add(d.getServiceRequestId());
        }
        Map<String, Asset> assetMap = findAssetsMap(assetIds);
        Map<String, User> userMap = findUsersMap(userIds);
        Map<String, ServiceRequest> srMap = findServiceRequestsMap(srIds);
        return list.stream().map(d -> populateDeliverable(d, assetMap, userMap, srMap)).toList();
    }

    public List<Map<String, Object>> populateAssets(List<Asset> list) {
        if (list == null || list.isEmpty()) return List.of();
        Set<String> userIds = list.stream().map(Asset::getUploadedBy).filter(StringUtils::hasText).collect(Collectors.toSet());
        Map<String, User> userMap = findUsersMap(userIds);
        return list.stream().map(a -> populateAsset(a, userMap)).toList();
    }

    public List<Map<String, Object>> populateAssignments(List<Assignment> list) {
        if (list == null || list.isEmpty()) return List.of();
        Set<String> userIds = new HashSet<>();
        Set<String> srIds = new HashSet<>();
        for (Assignment a : list) {
            if (StringUtils.hasText(a.getAssignedTo())) userIds.add(a.getAssignedTo());
            if (StringUtils.hasText(a.getAssignedBy())) userIds.add(a.getAssignedBy());
            if (StringUtils.hasText(a.getServiceRequestId())) srIds.add(a.getServiceRequestId());
        }
        Map<String, User> userMap = findUsersMap(userIds);
        Map<String, ServiceRequest> srMap = findServiceRequestsMap(srIds);
        return list.stream().map(a -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("_id", a.getId());
            m.put("id", a.getId());
            m.put("projectId", a.getProjectId());
            m.put("serviceRequestId", a.getServiceRequestId() != null ? serviceRequestSummary(srMap.get(a.getServiceRequestId())) : null);
            m.put("assignedTo", a.getAssignedTo() != null ? userSummary(userMap.get(a.getAssignedTo()), true, true) : null);
            m.put("assignedBy", a.getAssignedBy() != null ? userSummary(userMap.get(a.getAssignedBy()), true, false) : null);
            m.put("roleOnProject", a.getRoleOnProject());
            m.put("notes", a.getNotes());
            m.put("assignedAt", a.getAssignedAt());
            m.put("createdAt", a.getCreatedAt());
            m.put("updatedAt", a.getUpdatedAt());
            return m;
        }).toList();
    }

    public List<Map<String, Object>> populateComments(List<Comment> list) {
        if (list == null || list.isEmpty()) return List.of();
        Set<String> userIds = list.stream().map(Comment::getAuthorId).filter(StringUtils::hasText).collect(Collectors.toSet());
        Set<String> delivIds = list.stream().map(Comment::getDeliverableId).filter(StringUtils::hasText).collect(Collectors.toSet());
        Map<String, User> userMap = findUsersMap(userIds);
        Map<String, Deliverable> delivMap = findDeliverablesMap(delivIds);
        return list.stream().map(c -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("_id", c.getId());
            m.put("id", c.getId());
            m.put("projectId", c.getProjectId());
            m.put("workspaceId", c.getWorkspaceId());
            m.put("deliverableId", c.getDeliverableId() != null ? deliverableSummary(delivMap.get(c.getDeliverableId())) : null);
            m.put("authorId", c.getAuthorId() != null ? userSummary(userMap.get(c.getAuthorId()), true, true) : null);
            m.put("message", c.getMessage());
            m.put("isInternal", c.getIsInternal());
            m.put("createdAt", c.getCreatedAt());
            m.put("updatedAt", c.getUpdatedAt());
            return m;
        }).toList();
    }

    public List<Map<String, Object>> populateRevisions(List<RevisionRequest> list) {
        if (list == null || list.isEmpty()) return List.of();
        Set<String> delivIds = new HashSet<>();
        Set<String> userIds = new HashSet<>();
        Set<String> coIds = new HashSet<>();
        for (RevisionRequest r : list) {
            if (StringUtils.hasText(r.getDeliverableId())) delivIds.add(r.getDeliverableId());
            if (StringUtils.hasText(r.getRequestedBy())) userIds.add(r.getRequestedBy());
            if (StringUtils.hasText(r.getAssessedBy())) userIds.add(r.getAssessedBy());
            if (r.getResponse() != null && StringUtils.hasText(r.getResponse().getRespondedBy())) {
                userIds.add(r.getResponse().getRespondedBy());
            }
            if (StringUtils.hasText(r.getChangeOrderId())) coIds.add(r.getChangeOrderId());
        }
        Map<String, Deliverable> delivMap = findDeliverablesMap(delivIds);
        Map<String, User> userMap = findUsersMap(userIds);
        Map<String, ChangeOrder> coMap = findChangeOrdersMap(coIds);
        return list.stream().map(r -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("_id", r.getId());
            m.put("id", r.getId());
            m.put("deliverableId", r.getDeliverableId() != null ? deliverableSummary(delivMap.get(r.getDeliverableId())) : null);
            m.put("projectId", r.getProjectId());
            m.put("workspaceId", r.getWorkspaceId());
            m.put("requestedBy", r.getRequestedBy() != null ? userSummary(userMap.get(r.getRequestedBy()), true, false) : null);
            m.put("requestedByName", r.getRequestedByName());
            m.put("requestedByEmail", r.getRequestedByEmail());
            m.put("attachmentAssetId", r.getAttachmentAssetId());
            m.put("attachmentName", r.getAttachmentName());
            m.put("description", r.getDescription());
            m.put("pin", r.getPin());
            m.put("pinNumber", r.getPinNumber());
            m.put("assessment", r.getAssessment());
            m.put("additionalCost", r.getAdditionalCost());
            m.put("deadlineImpactDays", r.getDeadlineImpactDays());
            m.put("assessedBy", r.getAssessedBy() != null ? userSummary(userMap.get(r.getAssessedBy()), true, false) : null);
            m.put("assessedAt", r.getAssessedAt());
            m.put("assessmentReason", r.getAssessmentReason());
            m.put("exceededIncludedRounds", r.getExceededIncludedRounds());
            if (r.getChangeOrderId() != null && coMap.containsKey(r.getChangeOrderId())) {
                ChangeOrder co = coMap.get(r.getChangeOrderId());
                Map<String, Object> coSummary = new LinkedHashMap<>();
                coSummary.put("_id", co.getId());
                coSummary.put("id", co.getId());
                coSummary.put("title", co.getTitle());
                coSummary.put("status", co.getStatus());
                coSummary.put("additionalAmount", co.getAdditionalAmount());
                m.put("changeOrderId", coSummary);
            } else {
                m.put("changeOrderId", r.getChangeOrderId());
            }
            m.put("status", r.getStatus());
            Map<String, Object> respMap = new LinkedHashMap<>();
            if (r.getResponse() != null) {
                respMap.put("message", r.getResponse().getMessage());
                respMap.put("respondedBy", r.getResponse().getRespondedBy() != null
                    ? userSummary(userMap.get(r.getResponse().getRespondedBy()), true, false) : null);
                respMap.put("respondedAt", r.getResponse().getRespondedAt());
            }
            m.put("response", respMap);
            m.put("createdAt", r.getCreatedAt());
            m.put("updatedAt", r.getUpdatedAt());
            return m;
        }).toList();
    }

    public List<Map<String, Object>> populateChangeOrders(List<ChangeOrder> list) {
        if (list == null || list.isEmpty()) return List.of();
        Set<String> userIds = new HashSet<>();
        Set<String> revIds = new HashSet<>();
        for (ChangeOrder co : list) {
            if (StringUtils.hasText(co.getCreatedBy())) userIds.add(co.getCreatedBy());
            if (StringUtils.hasText(co.getRespondedBy())) userIds.add(co.getRespondedBy());
            if (co.getRevisionRequestIds() != null) revIds.addAll(co.getRevisionRequestIds());
        }
        Map<String, User> userMap = findUsersMap(userIds);
        Map<String, RevisionRequest> revMap = findRevisionsMap(revIds);
        return list.stream().map(co -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("_id", co.getId());
            m.put("id", co.getId());
            m.put("workspaceId", co.getWorkspaceId());
            m.put("projectId", co.getProjectId());
            List<Map<String, Object>> revs = (co.getRevisionRequestIds() != null ? co.getRevisionRequestIds() : List.<String>of())
                .stream()
                .map(revMap::get)
                .filter(Objects::nonNull)
                .map(r -> {
                    Map<String, Object> rm = new LinkedHashMap<>();
                    rm.put("_id", r.getId());
                    rm.put("id", r.getId());
                    rm.put("description", r.getDescription());
                    rm.put("pinNumber", r.getPinNumber());
                    rm.put("pin", r.getPin());
                    rm.put("assessment", r.getAssessment());
                    rm.put("additionalCost", r.getAdditionalCost());
                    return rm;
                })
                .toList();
            m.put("revisionRequestIds", revs);
            m.put("title", co.getTitle());
            m.put("reason", co.getReason());
            m.put("currency", co.getCurrency());
            m.put("originalProjectPrice", co.getOriginalProjectPrice());
            m.put("additionalAmount", co.getAdditionalAmount());
            m.put("revisedProjectPrice", co.getRevisedProjectPrice());
            m.put("deadlineImpactDays", co.getDeadlineImpactDays());
            m.put("status", co.getStatus());
            m.put("paymentStatus", co.getPaymentStatus());
            m.put("paidAt", co.getPaidAt());
            m.put("paymentMethod", co.getPaymentMethod());
            m.put("paymentReference", co.getPaymentReference());
            m.put("invoiceNumber", co.getInvoiceNumber());
            m.put("stripeSessionId", co.getStripeSessionId());
            m.put("createdBy", co.getCreatedBy() != null ? userSummary(userMap.get(co.getCreatedBy()), true, false) : null);
            m.put("respondedBy", co.getRespondedBy() != null ? userSummary(userMap.get(co.getRespondedBy()), true, false) : null);
            m.put("respondedByName", co.getRespondedByName());
            m.put("respondedAt", co.getRespondedAt());
            m.put("responseNotes", co.getResponseNotes());
            m.put("createdAt", co.getCreatedAt());
            m.put("updatedAt", co.getUpdatedAt());
            return m;
        }).toList();
    }

    public List<Map<String, Object>> populateActivityLogs(List<ActivityLog> list) {
        if (list == null || list.isEmpty()) return List.of();
        Set<String> userIds = list.stream().map(ActivityLog::getActorId).filter(StringUtils::hasText).collect(Collectors.toSet());
        Map<String, User> userMap = findUsersMap(userIds);
        return list.stream().map(a -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("_id", a.getId());
            m.put("id", a.getId());
            m.put("actorId", a.getActorId() != null ? userSummary(userMap.get(a.getActorId()), true, false) : null);
            m.put("actorName", a.getActorName());
            m.put("projectId", a.getProjectId());
            m.put("workspaceId", a.getWorkspaceId());
            m.put("action", a.getAction());
            m.put("entityType", a.getEntityType());
            m.put("entityId", a.getEntityId());
            m.put("metadata", a.getMetadata());
            m.put("timestamp", a.getTimestamp());
            m.put("createdAt", a.getCreatedAt());
            return m;
        }).toList();
    }

    public List<Map<String, Object>> populateNotifications(List<Notification> list) {
        if (list == null || list.isEmpty()) return List.of();
        Set<String> projIds = list.stream().map(Notification::getRelatedProjectId).filter(StringUtils::hasText).collect(Collectors.toSet());
        Map<String, Project> projMap = findProjectsMap(projIds);
        return list.stream().map(n -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("_id", n.getId());
            m.put("id", n.getId());
            m.put("recipientId", n.getRecipientId());
            m.put("type", n.getType());
            m.put("title", n.getTitle());
            m.put("message", n.getMessage());
            if (n.getRelatedProjectId() != null && projMap.containsKey(n.getRelatedProjectId())) {
                Project p = projMap.get(n.getRelatedProjectId());
                Map<String, Object> pm = new LinkedHashMap<>();
                pm.put("_id", p.getId());
                pm.put("id", p.getId());
                pm.put("name", p.getName());
                pm.put("projectCode", p.getProjectCode());
                pm.put("status", p.getStatus());
                m.put("relatedProjectId", pm);
            } else {
                m.put("relatedProjectId", n.getRelatedProjectId());
            }
            m.put("readAt", n.getReadAt());
            m.put("createdAt", n.getCreatedAt());
            m.put("updatedAt", n.getUpdatedAt());
            return m;
        }).toList();
    }

    public Map<String, User> findUsersMap(Set<String> ids) {
        if (ids == null || ids.isEmpty()) return Map.of();
        return userRepository.findAllById(ids).stream().collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));
    }

    public Map<String, Organization> findOrgsMap(Set<String> ids) {
        if (ids == null || ids.isEmpty()) return Map.of();
        return organizationRepository.findAllById(ids).stream().collect(Collectors.toMap(Organization::getId, Function.identity(), (a, b) -> a));
    }

    public Map<String, Asset> findAssetsMap(Set<String> ids) {
        if (ids == null || ids.isEmpty()) return Map.of();
        return assetRepository.findAllById(ids).stream().collect(Collectors.toMap(Asset::getId, Function.identity(), (a, b) -> a));
    }

    public Map<String, Deliverable> findDeliverablesMap(Set<String> ids) {
        if (ids == null || ids.isEmpty()) return Map.of();
        return deliverableRepository.findAllById(ids).stream().collect(Collectors.toMap(Deliverable::getId, Function.identity(), (a, b) -> a));
    }

    public Map<String, ServiceRequest> findServiceRequestsMap(Set<String> ids) {
        if (ids == null || ids.isEmpty()) return Map.of();
        return serviceRequestRepository.findAllById(ids).stream().collect(Collectors.toMap(ServiceRequest::getId, Function.identity(), (a, b) -> a));
    }

    public Map<String, ChangeOrder> findChangeOrdersMap(Set<String> ids) {
        if (ids == null || ids.isEmpty()) return Map.of();
        return changeOrderRepository.findAllById(ids).stream().collect(Collectors.toMap(ChangeOrder::getId, Function.identity(), (a, b) -> a));
    }

    public Map<String, RevisionRequest> findRevisionsMap(Set<String> ids) {
        if (ids == null || ids.isEmpty()) return Map.of();
        return revisionRequestRepository.findAllById(ids).stream().collect(Collectors.toMap(RevisionRequest::getId, Function.identity(), (a, b) -> a));
    }

    public Map<String, Project> findProjectsMap(Set<String> ids) {
        if (ids == null || ids.isEmpty()) return Map.of();
        return projectRepository.findAllById(ids).stream().collect(Collectors.toMap(Project::getId, Function.identity(), (a, b) -> a));
    }
}
