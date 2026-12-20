package com.archvizon.service.impl;

import com.archvizon.constant.ProjectStatuses;
import com.archvizon.constant.Roles;
import com.archvizon.dto.request.AssessRevisionRequest;
import com.archvizon.dto.request.RequestRevisionRequest;
import com.archvizon.dto.request.RespondRevisionRequest;
import com.archvizon.entity.ActivityLog;
import com.archvizon.entity.Assignment;
import com.archvizon.entity.ChangeOrder;
import com.archvizon.entity.Deliverable;
import com.archvizon.entity.Project;
import com.archvizon.entity.RevisionRequest;
import com.archvizon.entity.User;
import com.archvizon.exception.BadRequestException;
import com.archvizon.exception.ForbiddenException;
import com.archvizon.exception.ResourceNotFoundException;
import com.archvizon.repository.ActivityLogRepository;
import com.archvizon.repository.AssignmentRepository;
import com.archvizon.repository.ChangeOrderRepository;
import com.archvizon.repository.DeliverableRepository;
import com.archvizon.repository.ProjectRepository;
import com.archvizon.repository.RevisionRequestRepository;
import com.archvizon.repository.UserRepository;
import com.archvizon.service.interfaces.EmailService;
import com.archvizon.service.interfaces.NotificationService;
import com.archvizon.service.interfaces.RealtimeService;
import com.archvizon.service.interfaces.RevisionService;
import com.archvizon.util.ObjectIdValidator;
import com.archvizon.util.PopulateHelper;
import com.archvizon.util.RevisionHelper;
import com.archvizon.util.WorkspaceAccessHelper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
public class RevisionServiceImpl implements RevisionService {

    private static final List<String> VALID_ASSESSMENTS = List.of("INCLUDED", "ADDITIONAL_WORK", "STUDIO_CORRECTION");

    private final RevisionRequestRepository revisionRequestRepository;
    private final DeliverableRepository deliverableRepository;
    private final ProjectRepository projectRepository;
    private final AssignmentRepository assignmentRepository;
    private final ChangeOrderRepository changeOrderRepository;
    private final ActivityLogRepository activityLogRepository;
    private final UserRepository userRepository;
    private final NotificationService notificationService;
    private final EmailService emailService;
    private final RealtimeService realtimeService;
    private final WorkspaceAccessHelper workspaceAccessHelper;
    private final RevisionHelper revisionHelper;
    private final PopulateHelper populateHelper;

    private Project verifyProjectAccess(User user, String projectId) {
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
        if (Roles.FIRM_OWNER.equals(user.getRole()) && !isOwner && !isSameOrg && !isInvitedClient) {
            throw new ForbiddenException("Access denied: You do not have permission to access this project");
        }
        if (Roles.VISUALIZATION_ARTIST.equals(user.getRole())
            && !assignmentRepository.existsByProjectIdAndAssignedTo(project.getId(), userId)) {
            throw new ForbiddenException("Access denied: You are not assigned to this project");
        }

        return project;
    }

    @Override
    public Map<String, Object> requestRevision(User user, String deliverableId, RequestRevisionRequest request) {
        String validDeliverableId = ObjectIdValidator.requireValid(deliverableId, "Invalid deliverable ID format");
        if (request == null || request.getDescription() == null || request.getDescription().isBlank()) {
            throw new BadRequestException("Revision description explaining required changes is required");
        }
        String trimmedDescription = request.getDescription().trim();

        RevisionHelper.PinResolution pinRes = revisionHelper.resolveRevisionPin(validDeliverableId, request.getPin());

        Deliverable deliverable = deliverableRepository.findById(validDeliverableId)
            .orElseThrow(() -> new ResourceNotFoundException("Deliverable not found"));
        Project project = projectRepository.findById(deliverable.getProjectId())
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, project.getWorkspaceId(), "project");

        String userId = user.getId();
        boolean isOwner = userId.equals(project.getOwnerId());
        boolean isSameOrg = user.getOrganizationId() != null
            && project.getOrganizationId() != null
            && user.getOrganizationId().equals(project.getOrganizationId());
        boolean isStaff = Roles.ADMIN.equals(user.getRole()) || Roles.PROJECT_MANAGER.equals(user.getRole());

        if (!isOwner && !isSameOrg && !isStaff) {
            throw new ForbiddenException("Access denied: Only the firm owner or project manager can request revisions");
        }
        if ("PENDING_INTERNAL_REVIEW".equals(deliverable.getReviewStatus()) && Roles.FIRM_OWNER.equals(user.getRole())) {
            throw new BadRequestException("Cannot request revision on internal quality draft");
        }

        RevisionHelper.RoundLimitResult limitResult = revisionHelper.evaluateRevisionRoundLimit(project, deliverable.getId());
        String workspaceId = project.getWorkspaceId() != null ? project.getWorkspaceId() : user.getWorkspaceId();

        RevisionRequest revision = RevisionRequest.builder()
            .deliverableId(deliverable.getId())
            .projectId(project.getId())
            .workspaceId(workspaceId)
            .requestedBy(user.getId())
            .requestedByName(user.getName() != null ? user.getName() : "")
            .description(trimmedDescription)
            .pin(pinRes.normalizedPin() != null ? pinRes.normalizedPin() : new RevisionRequest.Pin())
            .pinNumber(pinRes.pinNumber())
            .assessment(limitResult.assessment())
            .additionalCost(limitResult.additionalCost())
            .assessmentReason(limitResult.assessmentReason())
            .exceededIncludedRounds(limitResult.exceededIncludedRounds())
            .status("OPEN")
            .build();

        RevisionRequest saved = revisionRequestRepository.save(revision);
        realtimeService.emitToProject(project.getId(), "revision", Map.of(
            "revisionId", saved.getId(),
            "deliverableId", deliverable.getId()
        ));

        deliverable.setReviewStatus("REVISION_REQUESTED");
        deliverableRepository.save(deliverable);

        if (ProjectStatuses.OWNER_REVIEW.equals(project.getStatus())
            && ProjectStatuses.isValidTransition(project.getStatus(), ProjectStatuses.REVISION_REQUESTED)) {
            project.setStatus(ProjectStatuses.REVISION_REQUESTED);
            projectRepository.save(project);
        }

        String preview = trimmedDescription.length() > 100 ? trimmedDescription.substring(0, 100) : trimmedDescription;
        notificationService.notifyStaff(
            "REVISION_REQUESTED",
            "Revision Request (PM Review Needed): " + project.getName(),
            (user.getName() != null ? user.getName() : "Client") + " requested changes on "
                + deliverable.getTitle() + " (v" + deliverable.getVersion() + "): \"" + preview + "\"",
            project.getId(),
            workspaceId
        );

        if (emailService.isConfigured()) {
            try {
                List<User> staff = workspaceId != null
                    ? userRepository.findByRoleInAndAccountStatusAndWorkspaceId(
                        List.of(Roles.PROJECT_MANAGER, Roles.ADMIN), "ACTIVE", workspaceId)
                    : userRepository.findByRoleInAndAccountStatus(
                        List.of(Roles.PROJECT_MANAGER, Roles.ADMIN), "ACTIVE");
                String pinLabel = pinRes.normalizedPin() != null ? pinRes.normalizedPin().getLocationLabel() : "";
                for (User member : staff) {
                    if (member.getEmail() != null && !member.getEmail().isBlank()) {
                        emailService.sendRevisionSubmittedToPmEmail(
                            member.getEmail(),
                            member.getName(),
                            user.getName() != null ? user.getName() : "Client",
                            user.getEmail() != null ? user.getEmail() : "",
                            project.getName(),
                            project.getProjectCode(),
                            deliverable.getTitle(),
                            deliverable.getVersion() != null ? deliverable.getVersion() : 1,
                            trimmedDescription,
                            pinLabel,
                            false
                        );
                    }
                }
            } catch (Exception ignored) {}
        }

        Map<String, Object> logMeta = new LinkedHashMap<>();
        logMeta.put("deliverableId", deliverable.getId());
        logMeta.put("deliverableTitle", deliverable.getTitle());
        logMeta.put("version", deliverable.getVersion());
        logMeta.put("description", trimmedDescription);
        if (pinRes.normalizedPin() != null) {
            logMeta.put("pin", pinRes.normalizedPin());
            logMeta.put("pinNumber", pinRes.pinNumber());
        }

        activityLogRepository.save(ActivityLog.builder()
            .actorId(user.getId())
            .actorName(user.getName() != null ? user.getName() : "")
            .projectId(project.getId())
            .workspaceId(workspaceId)
            .action("REVISION_REQUESTED")
            .entityType("REVISION")
            .entityId(saved.getId())
            .metadata(logMeta)
            .build());

        return populateHelper.populateRevisions(List.of(saved)).get(0);
    }

    @Override
    public List<Map<String, Object>> getDeliverableRevisions(User user, String deliverableId) {
        String validDeliverableId = ObjectIdValidator.requireValid(deliverableId, "Invalid deliverable ID format");
        Deliverable deliverable = deliverableRepository.findById(validDeliverableId)
            .orElseThrow(() -> new ResourceNotFoundException("Deliverable not found"));

        verifyProjectAccess(user, deliverable.getProjectId());

        List<RevisionRequest> revisions = revisionRequestRepository.findByDeliverableIdOrderByCreatedAtDesc(validDeliverableId);
        return filterPopulatedRevisionsForRole(user, populateHelper.populateRevisions(revisions));
    }

    @Override
    public List<Map<String, Object>> getProjectRevisions(User user, String projectId) {
        Project project = verifyProjectAccess(user, projectId);
        List<RevisionRequest> revisions = revisionRequestRepository.findByProjectIdOrderByCreatedAtDesc(project.getId());
        return filterPopulatedRevisionsForRole(user, populateHelper.populateRevisions(revisions));
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> filterPopulatedRevisionsForRole(User user, List<Map<String, Object>> populated) {
        if (!Roles.VISUALIZATION_ARTIST.equals(user.getRole())) {
            return populated;
        }
        return populated.stream().filter(rev -> {
            String assessment = String.valueOf(rev.get("assessment"));
            if ("PENDING".equals(assessment)) return false;
            if ("ADDITIONAL_WORK".equals(assessment)) {
                Object coObj = rev.get("changeOrderId");
                if (coObj instanceof Map<?, ?> coMap) {
                    return "APPROVED".equals(coMap.get("status"));
                }
                return false;
            }
            return true;
        }).toList();
    }

    @Override
    public Map<String, Object> assessRevision(User user, String revisionId, AssessRevisionRequest request) {
        if (!Roles.PROJECT_MANAGER.equals(user.getRole()) && !Roles.ADMIN.equals(user.getRole())) {
            throw new ForbiddenException("Access denied: Only Project Managers or Admins can classify revision requests");
        }
        String validId = ObjectIdValidator.requireValid(revisionId, "Invalid revision ID format");

        String assessment = request != null ? request.getAssessment() : null;
        if (assessment == null || !VALID_ASSESSMENTS.contains(assessment)) {
            throw new BadRequestException("Invalid assessment '" + assessment + "'. Must be one of: " + String.join(", ", VALID_ASSESSMENTS));
        }

        double parsedCost = request.getAdditionalCost() != null ? request.getAdditionalCost() : 0.0;
        int parsedDays = request.getDeadlineImpactDays() != null ? request.getDeadlineImpactDays() : 0;
        if (Double.isNaN(parsedCost) || parsedCost < 0) {
            throw new BadRequestException("Additional cost must be a non-negative number");
        }
        if (parsedDays < 0) {
            throw new BadRequestException("Deadline impact days must be a non-negative number");
        }

        RevisionRequest revision = revisionRequestRepository.findById(validId)
            .orElseThrow(() -> new ResourceNotFoundException("Revision request not found"));
        Project project = projectRepository.findById(revision.getProjectId())
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));
        Deliverable deliverable = revision.getDeliverableId() != null
            ? deliverableRepository.findById(revision.getDeliverableId()).orElse(null)
            : null;

        workspaceAccessHelper.assertWorkspaceAccess(user, project.getWorkspaceId(), "project");

        revision.setAssessment(assessment);
        revision.setAdditionalCost("ADDITIONAL_WORK".equals(assessment) ? parsedCost : 0.0);
        revision.setDeadlineImpactDays(parsedDays);
        revision.setAssessedBy(user.getId());
        revision.setAssessedAt(Instant.now());
        revision.setAssessmentReason(request.getAssessmentReason() != null ? request.getAssessmentReason().trim() : "");

        RevisionRequest saved = revisionRequestRepository.save(revision);
        Map<String, Object> ssePayload = new LinkedHashMap<>();
        ssePayload.put("revisionId", saved.getId());
        ssePayload.put("deliverableId", deliverable != null ? deliverable.getId() : saved.getDeliverableId());
        realtimeService.emitToProject(project.getId(), "revision", ssePayload);

        String delivTitle = deliverable != null && deliverable.getTitle() != null ? deliverable.getTitle() : "deliverable";
        if (project.getOwnerId() != null) {
            notificationService.createNotification(
                project.getOwnerId(),
                "REVISION_ASSESSED",
                "Revision Scope Assessed: " + project.getName(),
                "Revision on " + delivTitle + " classified as " + assessment.replace("_", " ") + ".",
                project.getId()
            );
        }

        if ("INCLUDED".equals(assessment) || "STUDIO_CORRECTION".equals(assessment)) {
            List<Assignment> assignments = assignmentRepository.findByProjectId(project.getId());
            String descPreview = saved.getDescription() != null && saved.getDescription().length() > 100
                ? saved.getDescription().substring(0, 100)
                : (saved.getDescription() != null ? saved.getDescription() : "");
            for (Assignment assign : assignments) {
                notificationService.createNotification(
                    assign.getAssignedTo(),
                    "REVISION_REQUESTED",
                    "Approved Revision Task: " + (deliverable != null ? deliverable.getTitle() : project.getName()),
                    "PM approved a " + assessment.replace("_", " ").toLowerCase() + " revision: \"" + descPreview + "\"",
                    project.getId()
                );
            }
        }

        String workspaceId = project.getWorkspaceId() != null ? project.getWorkspaceId() : user.getWorkspaceId();
        activityLogRepository.save(ActivityLog.builder()
            .actorId(user.getId())
            .actorName(user.getName() != null ? user.getName() : "")
            .projectId(project.getId())
            .workspaceId(workspaceId)
            .action("REVISION_ASSESSED")
            .entityType("REVISION")
            .entityId(saved.getId())
            .metadata(Map.of(
                "assessment", assessment,
                "additionalCost", saved.getAdditionalCost(),
                "deadlineImpactDays", saved.getDeadlineImpactDays(),
                "assessmentReason", saved.getAssessmentReason()
            ))
            .build());

        return populateHelper.populateRevisions(List.of(saved)).get(0);
    }

    @Override
    public Map<String, Object> respondToRevision(User user, String revisionId, RespondRevisionRequest request) {
        String validId = ObjectIdValidator.requireValid(revisionId, "Invalid revision ID format");
        if (request == null || request.getResponseMessage() == null || request.getResponseMessage().isBlank()) {
            throw new BadRequestException("Response message is required");
        }
        String trimmedResponse = request.getResponseMessage().trim();
        String status = request.getStatus() != null && !request.getStatus().isBlank() ? request.getStatus() : "RESOLVED";

        RevisionRequest revision = revisionRequestRepository.findById(validId)
            .orElseThrow(() -> new ResourceNotFoundException("Revision request not found"));
        Project project = projectRepository.findById(revision.getProjectId())
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));
        Deliverable deliverable = revision.getDeliverableId() != null
            ? deliverableRepository.findById(revision.getDeliverableId()).orElse(null)
            : null;

        workspaceAccessHelper.assertWorkspaceAccess(user, project.getWorkspaceId(), "project");
        boolean isStaff = Roles.ADMIN.equals(user.getRole()) || Roles.PROJECT_MANAGER.equals(user.getRole());

        if (!isStaff) {
            if (!assignmentRepository.existsByProjectIdAndAssignedTo(project.getId(), user.getId())) {
                throw new ForbiddenException("Access denied: You must be assigned to this project to respond to revisions");
            }
            if ("PENDING".equals(revision.getAssessment())) {
                throw new ForbiddenException("Access denied: Revision request must be assessed by a Project Manager before artist execution");
            }
            if ("ADDITIONAL_WORK".equals(revision.getAssessment())) {
                ChangeOrder co = revision.getChangeOrderId() != null
                    ? changeOrderRepository.findById(revision.getChangeOrderId()).orElse(null)
                    : null;
                if (co == null || !"APPROVED".equals(co.getStatus())) {
                    throw new ForbiddenException("Access denied: Additional work requests cannot be executed until the client approves the Change Order");
                }
            }
        }

        revision.setResponse(RevisionRequest.ResponseDetails.builder()
            .message(trimmedResponse)
            .respondedBy(user.getId())
            .respondedAt(Instant.now())
            .build());
        revision.setStatus(status);

        RevisionRequest saved = revisionRequestRepository.save(revision);
        Map<String, Object> ssePayload = new LinkedHashMap<>();
        ssePayload.put("revisionId", saved.getId());
        ssePayload.put("deliverableId", deliverable != null ? deliverable.getId() : saved.getDeliverableId());
        realtimeService.emitToProject(project.getId(), "revision", ssePayload);

        String preview = trimmedResponse.length() > 100 ? trimmedResponse.substring(0, 100) : trimmedResponse;
        notificationService.createNotification(
            project.getOwnerId(),
            "REVISION_RESPONDED",
            "Revision Responded: " + (deliverable != null ? deliverable.getTitle() : "Deliverable"),
            "The visualization team addressed your revision: \"" + preview + "...\"",
            project.getId()
        );

        String workspaceId = project.getWorkspaceId() != null ? project.getWorkspaceId() : user.getWorkspaceId();
        Map<String, Object> meta = new LinkedHashMap<>();
        if (deliverable != null) {
            meta.put("deliverableId", deliverable.getId());
        }
        meta.put("status", saved.getStatus());
        meta.put("response", trimmedResponse);

        activityLogRepository.save(ActivityLog.builder()
            .actorId(user.getId())
            .projectId(project.getId())
            .workspaceId(workspaceId)
            .action("REVISION_RESPONDED")
            .entityType("REVISION")
            .entityId(saved.getId())
            .metadata(meta)
            .build());

        return populateHelper.populateRevisions(List.of(saved)).get(0);
    }

    @Override
    public Map<String, Object> approveDeliverable(User user, String deliverableId) {
        String validId = ObjectIdValidator.requireValid(deliverableId, "Invalid deliverable ID format");
        Deliverable deliverable = deliverableRepository.findById(validId)
            .orElseThrow(() -> new ResourceNotFoundException("Deliverable not found"));
        Project project = projectRepository.findById(deliverable.getProjectId())
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, project.getWorkspaceId(), "project");

        String userId = user.getId();
        boolean isOwner = userId.equals(project.getOwnerId());
        boolean isSameOrg = user.getOrganizationId() != null
            && project.getOrganizationId() != null
            && user.getOrganizationId().equals(project.getOrganizationId());

        if (!isOwner && !isSameOrg && !Roles.ADMIN.equals(user.getRole())) {
            throw new ForbiddenException("Access denied: Only the firm owner can approve deliverables");
        }
        if ("PENDING_INTERNAL_REVIEW".equals(deliverable.getReviewStatus())) {
            throw new BadRequestException("Cannot approve deliverable while under internal quality review");
        }

        deliverable.setReviewStatus("APPROVED");
        deliverable.setApprovedBy(user.getId());
        deliverable.setApprovedAt(Instant.now());
        Deliverable saved = deliverableRepository.save(deliverable);

        List<Deliverable> visibleDeliverables = deliverableRepository
            .findByProjectIdAndReviewStatusNotOrderByCreatedAtDesc(project.getId(), "PENDING_INTERNAL_REVIEW");
        List<Deliverable> latestTracks = RevisionHelper.getLatestDeliverablePerTrack(visibleDeliverables);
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
                "Firm Owner approved version " + saved.getVersion() + " of " + saved.getTitle() + "!",
                project.getId()
            );
        }

        String workspaceId = project.getWorkspaceId() != null ? project.getWorkspaceId() : user.getWorkspaceId();
        notificationService.notifyStaff(
            "DELIVERABLE_APPROVED",
            "Owner Approval: " + project.getName(),
            saved.getTitle() + " (v" + saved.getVersion() + ") has been officially approved.",
            project.getId(),
            workspaceId
        );

        activityLogRepository.save(ActivityLog.builder()
            .actorId(user.getId())
            .projectId(project.getId())
            .workspaceId(workspaceId)
            .action("DELIVERABLE_APPROVED")
            .entityType("DELIVERABLE")
            .entityId(saved.getId())
            .metadata(Map.of(
                "title", saved.getTitle(),
                "version", saved.getVersion(),
                "approvedAt", saved.getApprovedAt().toString()
            ))
            .build());

        return populateHelper.populateDeliverables(List.of(saved)).get(0);
    }

    @Override
    public Project completeProject(User user, String projectId) {
        String validProjectId = ObjectIdValidator.requireValid(projectId, "Invalid project ID format");
        Project project = projectRepository.findById(validProjectId)
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, project.getWorkspaceId(), "project");

        String userId = user.getId();
        boolean isFirmOwner = Roles.FIRM_OWNER.equals(user.getRole())
            && (userId.equals(project.getOwnerId())
                || (user.getOrganizationId() != null && project.getOrganizationId() != null
                    && user.getOrganizationId().equals(project.getOrganizationId())));

        if (!Roles.ADMIN.equals(user.getRole()) && !Roles.PROJECT_MANAGER.equals(user.getRole()) && !isFirmOwner) {
            throw new ForbiddenException("Access denied: Only project managers, firm owners, or admins can complete projects");
        }

        List<Deliverable> deliverables = deliverableRepository.findByProjectId(project.getId());
        if (deliverables.isEmpty()) {
            throw new BadRequestException("Cannot complete project: No deliverables have been uploaded or produced");
        }

        List<Deliverable> latestTracks = RevisionHelper.getLatestDeliverablePerTrack(deliverables);
        long unapprovedCount = latestTracks.stream().filter(d -> !"APPROVED".equals(d.getReviewStatus())).count();
        if (unapprovedCount > 0) {
            throw new BadRequestException("Cannot complete project: " + unapprovedCount + " deliverable(s) remain unapproved");
        }

        if (!ProjectStatuses.isValidTransition(project.getStatus(), ProjectStatuses.COMPLETED)) {
            throw new BadRequestException("Invalid status transition from '" + project.getStatus() + "' to 'COMPLETED'");
        }

        project.setStatus(ProjectStatuses.COMPLETED);
        Project saved = projectRepository.save(project);

        notificationService.createNotification(
            project.getOwnerId(),
            "STATUS_CHANGED",
            "Project Completed: " + project.getName(),
            "All deliverables have been approved and the project is officially marked complete. High-resolution files are available in your portal.",
            project.getId()
        );

        String workspaceId = project.getWorkspaceId() != null ? project.getWorkspaceId() : user.getWorkspaceId();
        activityLogRepository.save(ActivityLog.builder()
            .actorId(user.getId())
            .projectId(project.getId())
            .workspaceId(workspaceId)
            .action("PROJECT_COMPLETED")
            .entityType("PROJECT")
            .entityId(project.getId())
            .metadata(Map.of("totalDeliverables", deliverables.size()))
            .build());

        return saved;
    }
}
