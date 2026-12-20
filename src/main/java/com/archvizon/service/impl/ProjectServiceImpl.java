package com.archvizon.service.impl;

import com.archvizon.config.AppProperties;
import com.archvizon.constant.ProjectStatuses;
import com.archvizon.constant.Roles;
import com.archvizon.dto.request.CreateProjectRequest;
import com.archvizon.dto.request.RespondClarificationRequest;
import com.archvizon.dto.request.UpdateProjectRequest;
import com.archvizon.dto.request.UpdateProjectStatusRequest;
import com.archvizon.dto.response.PaginationMetadata;
import com.archvizon.dto.response.ValidationErrorItem;
import com.archvizon.entity.*;
import com.archvizon.exception.BadRequestException;
import com.archvizon.exception.ForbiddenException;
import com.archvizon.exception.ResourceNotFoundException;
import com.archvizon.repository.*;
import com.archvizon.service.interfaces.*;
import com.archvizon.util.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.types.ObjectId;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProjectServiceImpl implements ProjectService {

    private static final Set<String> VALID_CURRENCIES = Set.of("INR", "USD", "EUR", "GBP", "AED");
    private static final Set<String> STUDIO_ONLY_TARGET_STATUSES = Set.of(
        ProjectStatuses.UNDER_REVIEW,
        ProjectStatuses.AWAITING_INFORMATION,
        ProjectStatuses.ASSIGNED,
        ProjectStatuses.IN_PROGRESS,
        ProjectStatuses.INTERNAL_REVIEW,
        ProjectStatuses.OWNER_REVIEW,
        ProjectStatuses.COMPLETED
    );
    private static final Set<String> ARTIST_HIDDEN_ACTIVITY_ACTIONS = Set.of(
        "CHANGE_ORDER_CREATED",
        "CHANGE_ORDER_APPROVED",
        "CHANGE_ORDER_REJECTED",
        "REVIEW_LINK_GENERATED",
        "REVIEW_LINK_ROTATED",
        "REVIEW_LINK_REVOKED",
        "REVIEW_LINK_EMAILED",
        "REVISION_ASSESSED"
    );

    private final ProjectRepository projectRepository;
    private final ServiceRequestRepository serviceRequestRepository;
    private final AssetRepository assetRepository;
    private final AssignmentRepository assignmentRepository;
    private final DeliverableRepository deliverableRepository;
    private final RevisionRequestRepository revisionRequestRepository;
    private final ChangeOrderRepository changeOrderRepository;
    private final CommentRepository commentRepository;
    private final ClientInviteRepository clientInviteRepository;
    private final ActivityLogRepository activityLogRepository;
    private final WorkspaceRepository workspaceRepository;
    private final NotificationService notificationService;
    private final StorageService storageService;
    private final EmailService emailService;
    private final InvoiceService invoiceService;
    private final WorkspaceAccessHelper workspaceAccessHelper;
    private final PopulateHelper populateHelper;
    private final AppProperties appProperties;
    private final MongoTemplate mongoTemplate;

    private final SecureRandom secureRandom = new SecureRandom();

    @Override
    public Map<String, Object> createProject(User user, CreateProjectRequest request) {
        if ("EXTERNAL_CLIENT".equals(user.getAccountType())) {
            throw new ForbiddenException("Access denied: External client accounts cannot create new studio projects");
        }
        if (!Roles.FIRM_OWNER.equals(user.getRole()) && !Roles.ADMIN.equals(user.getRole())) {
            throw new ForbiddenException("Access denied: Only Firm Owners can create new projects");
        }

        validateAgreementMap(request.getAgreement());
        Project.Agreement normalizedAgreement = normalizeAgreement(request.getAgreement(), null);
        String workspaceId = ObjectIdValidator.normalizeNullable(user.getWorkspaceId());

        workspaceAccessHelper.assertWorkspacePlanQuota(workspaceId, "projects", 0L);

        Project project = Project.builder()
            .projectCode(generateProjectCode())
            .name(request.getName().trim())
            .description(request.getDescription() != null ? request.getDescription().trim() : "")
            .propertyType(StringUtils.hasText(request.getPropertyType()) ? request.getPropertyType() : "RESIDENTIAL")
            .location(request.getLocation() != null ? request.getLocation() : new Project.Location())
            .deadline(request.getDeadline())
            .ownerId(user.getId())
            .organizationId(ObjectIdValidator.normalizeNullable(user.getOrganizationId()))
            .workspaceId(workspaceId)
            .agreement(normalizedAgreement != null ? normalizedAgreement : new Project.Agreement())
            .status(ProjectStatuses.DRAFT)
            .metadata(request.getMetadata() != null ? request.getMetadata() : new HashMap<>())
            .build();

        project = projectRepository.save(project);

        List<ServiceRequest> createdServices = new ArrayList<>();
        List<CreateProjectRequest.ServiceItemDto> servicesToCreate = request.getServices();
        if (servicesToCreate == null || servicesToCreate.isEmpty()) {
            servicesToCreate = createDefaultServicesFromTemplate(request.getTemplate());
        }

        for (CreateProjectRequest.ServiceItemDto s : servicesToCreate) {
            if (StringUtils.hasText(s.getServiceType())) {
                ServiceRequest doc = ServiceRequest.builder()
                    .projectId(project.getId())
                    .serviceType(s.getServiceType())
                    .requirements(buildRequirements(s.getRequirements()))
                    .stylePreferences(buildStylePreferences(s.getStylePreferences()))
                    .outputSpecifications(buildOutputSpecifications(s.getOutputSpecifications()))
                    .build();
                doc = serviceRequestRepository.save(doc);
                createdServices.add(doc);
            }
        }

        logActivity(user.getId(), user.getName(), project, "PROJECT_CREATED", "PROJECT", project.getId(),
            Map.of("projectCode", project.getProjectCode(), "name", project.getName()));

        return Map.of(
            "project", project,
            "services", createdServices
        );
    }

    @Override
    public Map<String, Object> getProjects(
        User user, int page, int limit, String status, String propertyType, String search, String ownerId, String assignedTo
    ) {
        int pageNum = Math.max(1, page);
        int limitNum = Math.min(50, Math.max(1, limit));
        Pageable pageable = PageRequest.of(pageNum - 1, limitNum, Sort.by(Sort.Direction.DESC, "createdAt"));

        Query query = new Query();
        List<Criteria> conditions = new ArrayList<>();

        if (StringUtils.hasText(user.getWorkspaceId())) {
            conditions.add(Criteria.where("workspaceId").is(toIdVal(user.getWorkspaceId())));
        }

        if ("EXTERNAL_CLIENT".equals(user.getAccountType())) {
            conditions.add(Criteria.where("invitedClientIds").is(toIdVal(user.getId())));
        } else if (Roles.FIRM_OWNER.equals(user.getRole())) {
            boolean isFirstOwner = workspaceAccessHelper.isFirstFirmOwner(user, null, null);
            if (!(isFirstOwner && StringUtils.hasText(user.getWorkspaceId()))) {
                if (StringUtils.hasText(user.getOrganizationId())) {
                    conditions.add(new Criteria().orOperator(
                        Criteria.where("ownerId").is(toIdVal(user.getId())),
                        Criteria.where("organizationId").is(toIdVal(user.getOrganizationId()))
                    ));
                } else {
                    conditions.add(Criteria.where("ownerId").is(toIdVal(user.getId())));
                }
            }
        } else if (Roles.VISUALIZATION_ARTIST.equals(user.getRole())) {
            List<Object> assignedIds = assignmentRepository.findByAssignedTo(user.getId())
                .stream().map(Assignment::getProjectId).filter(StringUtils::hasText).distinct().map(this::toIdVal).toList();
            conditions.add(Criteria.where("_id").in(assignedIds));
        } else if (Roles.PROJECT_MANAGER.equals(user.getRole())) {
            if (StringUtils.hasText(user.getOrganizationId())) {
                List<Object> assignedIds = assignmentRepository.findByAssignedTo(user.getId())
                    .stream().map(Assignment::getProjectId).filter(StringUtils::hasText).distinct().map(this::toIdVal).toList();
                conditions.add(new Criteria().orOperator(
                    Criteria.where("organizationId").is(toIdVal(user.getOrganizationId())),
                    Criteria.where("_id").in(assignedIds)
                ));
            } else if (StringUtils.hasText(ownerId)) {
                conditions.add(Criteria.where("ownerId").is(toIdVal(ownerId)));
            }
        } else if (Roles.ADMIN.equals(user.getRole()) && StringUtils.hasText(ownerId)) {
            conditions.add(Criteria.where("ownerId").is(toIdVal(ownerId)));
        }

        if (StringUtils.hasText(assignedTo) && (Roles.ADMIN.equals(user.getRole()) || Roles.PROJECT_MANAGER.equals(user.getRole()))) {
            List<Object> staffProjectIds = assignmentRepository.findByAssignedTo(assignedTo)
                .stream().map(Assignment::getProjectId).filter(StringUtils::hasText).distinct().map(this::toIdVal).toList();
            conditions.add(Criteria.where("_id").in(staffProjectIds));
        }

        if (StringUtils.hasText(status)) {
            conditions.add(Criteria.where("status").is(status.trim()));
        }
        if (StringUtils.hasText(propertyType)) {
            conditions.add(Criteria.where("propertyType").is(propertyType.trim()));
        }
        if (StringUtils.hasText(search)) {
            String escaped = Pattern.quote(search.trim());
            conditions.add(new Criteria().orOperator(
                Criteria.where("name").regex(escaped, "i"),
                Criteria.where("projectCode").regex(escaped, "i")
            ));
        }

        if (!conditions.isEmpty()) {
            query.addCriteria(new Criteria().andOperator(conditions.toArray(new Criteria[0])));
        }

        long total = mongoTemplate.count(query, Project.class);
        query.with(pageable);
        List<Project> projects = mongoTemplate.find(query, Project.class);

        List<String> projectIds = projects.stream().map(Project::getId).toList();
        List<ServiceRequest> allServices = projectIds.isEmpty()
            ? List.of()
            : serviceRequestRepository.findByProjectIdIn(projectIds);
        Map<String, List<Map<String, Object>>> servicesByProjectId = new HashMap<>();
        for (ServiceRequest sr : allServices) {
            Map<String, Object> srSummary = new LinkedHashMap<>();
            srSummary.put("_id", sr.getId());
            srSummary.put("id", sr.getId());
            srSummary.put("projectId", sr.getProjectId());
            srSummary.put("serviceType", sr.getServiceType());
            srSummary.put("status", sr.getStatus());
            servicesByProjectId.computeIfAbsent(sr.getProjectId(), k -> new ArrayList<>()).add(srSummary);
        }

        Set<String> ownerIds = projects.stream().map(Project::getOwnerId).filter(StringUtils::hasText).collect(Collectors.toSet());
        Set<String> orgIds = projects.stream().map(Project::getOrganizationId).filter(StringUtils::hasText).collect(Collectors.toSet());
        Map<String, User> ownerCache = populateHelper.findUsersMap(ownerIds);
        Map<String, Organization> orgCache = populateHelper.findOrgsMap(orgIds);

        boolean isArtist = Roles.VISUALIZATION_ARTIST.equals(user.getRole());

        List<Map<String, Object>> projectsWithServices = projects.stream().map(p -> {
            Map<String, Object> m = toProjectMap(p, ownerCache.get(p.getOwnerId()), orgCache.get(p.getOrganizationId()), isArtist);
            m.put("services", servicesByProjectId.getOrDefault(p.getId(), Collections.emptyList()));
            return m;
        }).toList();

        PaginationMetadata pagination = PaginationMetadata.builder()
            .page(pageNum)
            .limit(limitNum)
            .total(total)
            .totalPages((int) Math.ceil((double) total / limitNum))
            .build();

        return Map.of(
            "projects", projectsWithServices,
            "pagination", pagination
        );
    }

    @Override
    public Map<String, Object> getProjectById(User user, String projectId) {
        ObjectIdValidator.requireValid(projectId, "Invalid project ID format");
        Project project = projectRepository.findById(projectId)
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, project.getWorkspaceId(), "project");

        String userId = user.getId();
        boolean isProjectOwner = Objects.equals(project.getOwnerId(), userId);
        boolean isInvitedClient = project.getInvitedClientIds() != null && project.getInvitedClientIds().contains(userId);
        boolean isSameOrg = StringUtils.hasText(user.getOrganizationId())
            && Objects.equals(project.getOrganizationId(), user.getOrganizationId());
        boolean isFirstOwner = workspaceAccessHelper.isFirstFirmOwner(user, project.getOrganizationId(), project.getWorkspaceId());

        if ("EXTERNAL_CLIENT".equals(user.getAccountType()) && !isInvitedClient && !isProjectOwner) {
            throw new ForbiddenException("Access denied: You were not invited to this project");
        }
        if (Roles.FIRM_OWNER.equals(user.getRole()) && !isProjectOwner && !isSameOrg && !isFirstOwner && !isInvitedClient) {
            throw new ForbiddenException("Access denied: You do not have permission to view this project");
        }
        if (Roles.VISUALIZATION_ARTIST.equals(user.getRole())) {
            if (!assignmentRepository.existsByProjectIdAndAssignedTo(project.getId(), userId)) {
                throw new ForbiddenException("Access denied: You are not assigned to this project");
            }
        }
        if (Roles.PROJECT_MANAGER.equals(user.getRole()) && StringUtils.hasText(user.getOrganizationId())
            && StringUtils.hasText(project.getOrganizationId()) && !isSameOrg) {
            if (!assignmentRepository.existsByProjectIdAndAssignedTo(project.getId(), userId)) {
                throw new ForbiddenException("Access denied: Project belongs to another organization");
            }
        }

        List<ServiceRequest> serviceRequests = serviceRequestRepository.findByProjectId(project.getId());
        List<Asset> assets = assetRepository.findByProjectIdOrderByCreatedAtDesc(project.getId());
        List<Assignment> assignments = assignmentRepository.findByProjectIdOrderByCreatedAtDesc(project.getId());

        List<Deliverable> deliverables = Roles.FIRM_OWNER.equals(user.getRole())
            ? deliverableRepository.findByProjectIdAndReviewStatusNotOrderByCreatedAtDesc(project.getId(), "PENDING_INTERNAL_REVIEW")
            : deliverableRepository.findByProjectIdOrderByCreatedAtDesc(project.getId());

        List<RevisionRequest> allRevisions = revisionRequestRepository.findByProjectIdOrderByCreatedAtDesc(project.getId());
        List<ChangeOrder> changeOrders = changeOrderRepository.findByProjectIdOrderByCreatedAtDesc(project.getId());

        List<Comment> comments = Roles.FIRM_OWNER.equals(user.getRole())
            ? commentRepository.findByProjectIdAndIsInternalFalseOrderByCreatedAtAsc(project.getId())
            : commentRepository.findByProjectIdOrderByCreatedAtAsc(project.getId());

        List<ActivityLog> recentActivity = activityLogRepository.findTop20ByProjectIdOrderByTimestampDesc(project.getId());

        Set<String> approvedCoIds = changeOrders.stream()
            .filter(co -> "APPROVED".equals(co.getStatus()))
            .map(ChangeOrder::getId)
            .collect(Collectors.toSet());
        Set<String> approvedRevIds = new HashSet<>();
        for (ChangeOrder co : changeOrders) {
            if ("APPROVED".equals(co.getStatus()) && co.getRevisionRequestIds() != null) {
                approvedRevIds.addAll(co.getRevisionRequestIds());
            }
        }

        boolean isArtist = Roles.VISUALIZATION_ARTIST.equals(user.getRole());

        List<RevisionRequest> visibleRevisions = isArtist
            ? allRevisions.stream().filter(rev -> {
                if ("PENDING".equals(rev.getAssessment())) return false;
                if (!"ADDITIONAL_WORK".equals(rev.getAssessment())) return true;
                String coId = rev.getChangeOrderId() != null ? rev.getChangeOrderId() : "";
                return (!coId.isEmpty() && approvedCoIds.contains(coId)) || approvedRevIds.contains(rev.getId());
            }).toList()
            : allRevisions;

        Map<String, Object> commercialSummary = isArtist
            ? null
            : CommercialSummaryHelper.computeCommercialSummary(project, allRevisions, changeOrders);

        User ownerUser = StringUtils.hasText(project.getOwnerId())
            ? populateHelper.findUsersMap(Set.of(project.getOwnerId())).get(project.getOwnerId()) : null;
        Organization orgObj = StringUtils.hasText(project.getOrganizationId())
            ? populateHelper.findOrgsMap(Set.of(project.getOrganizationId())).get(project.getOrganizationId()) : null;

        Map<String, Object> safeProject = toProjectMap(project, ownerUser, orgObj, isArtist);

        List<ActivityLog> safeActivity = recentActivity;
        if (isArtist) {
            Set<String> visibleRevIds = visibleRevisions.stream().map(RevisionRequest::getId).collect(Collectors.toSet());
            safeActivity = recentActivity.stream().filter(log -> {
                if (ARTIST_HIDDEN_ACTIVITY_ACTIONS.contains(log.getAction())) {
                    return false;
                }
                if ("REVISION_REQUESTED".equals(log.getAction()) && StringUtils.hasText(log.getEntityId())) {
                    return visibleRevIds.contains(log.getEntityId());
                }
                return true;
            }).toList();
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("project", safeProject);
        response.put("serviceRequests", serviceRequests);
        response.put("assets", populateHelper.populateAssets(assets));
        response.put("assignments", populateHelper.populateAssignments(assignments));
        response.put("deliverables", populateHelper.populateDeliverables(deliverables));
        response.put("revisions", populateHelper.populateRevisions(visibleRevisions));
        response.put("changeOrders", isArtist ? List.of() : populateHelper.populateChangeOrders(changeOrders));
        response.put("commercialSummary", commercialSummary);
        response.put("comments", populateHelper.populateComments(comments));
        response.put("recentActivity", populateHelper.populateActivityLogs(safeActivity));
        return response;
    }

    @Override
    public Project updateProject(User user, String projectId, UpdateProjectRequest request) {
        ObjectIdValidator.requireValid(projectId, "Invalid project ID format");
        Project project = projectRepository.findById(projectId)
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, project.getWorkspaceId(), "project");

        boolean isOwner = Objects.equals(project.getOwnerId(), user.getId())
            || (StringUtils.hasText(user.getOrganizationId()) && Objects.equals(project.getOrganizationId(), user.getOrganizationId()));
        boolean isFirstOwner = workspaceAccessHelper.isFirstFirmOwner(user, project.getOrganizationId(), project.getWorkspaceId());
        boolean isStaff = Roles.ADMIN.equals(user.getRole()) || Roles.PROJECT_MANAGER.equals(user.getRole());

        if (!isOwner && !isFirstOwner && !isStaff) {
            throw new ForbiddenException("Access denied: You do not have permission to edit this project");
        }

        if (StringUtils.hasText(request.getStatus()) && !request.getStatus().equals(project.getStatus())) {
            if (!ProjectStatuses.isValidTransition(project.getStatus(), request.getStatus())) {
                throw new BadRequestException("Invalid status transition from '" + project.getStatus() + "' to '" + request.getStatus() + "'");
            }
        }

        if ((ProjectStatuses.COMPLETED.equals(project.getStatus()) || ProjectStatuses.CANCELLED.equals(project.getStatus()))
            && !Roles.ADMIN.equals(user.getRole()) && !isFirstOwner) {
            throw new BadRequestException("Cannot modify a project in '" + project.getStatus() + "' status");
        }

        validateAgreementMap(request.getAgreement());

        Map<String, Object> agreementDiff = Collections.emptyMap();
        if (request.getAgreement() != null) {
            if (project.getAgreement() != null && project.getAgreement().getLockedAt() != null
                && !Roles.ADMIN.equals(user.getRole()) && !isFirstOwner) {
                throw new ForbiddenException(
                    "Project agreement is locked after sign-off. Only an Administrator or primary Firm Owner can edit locked terms or issue a Change Order."
                );
            }
            Project.Agreement prev = project.getAgreement();
            Project.Agreement next = normalizeAgreement(request.getAgreement(), prev);
            agreementDiff = computeAgreementDiff(prev, next);
            project.setAgreement(next);
        }

        Map<String, Object> fieldDiffs = new LinkedHashMap<>();
        List<String> updatedFields = new ArrayList<>();

        if (StringUtils.hasText(request.getName()) && !request.getName().trim().equals(project.getName())) {
            fieldDiffs.put("name", Map.of("before", nvl(project.getName()), "after", request.getName().trim()));
            project.setName(request.getName().trim());
            updatedFields.add("name");
        }
        if (request.getDescription() != null && !request.getDescription().trim().equals(project.getDescription())) {
            fieldDiffs.put("description", Map.of("before", nvl(project.getDescription()), "after", request.getDescription().trim()));
            project.setDescription(request.getDescription().trim());
            updatedFields.add("description");
        }
        if (StringUtils.hasText(request.getPropertyType()) && !request.getPropertyType().equals(project.getPropertyType())) {
            fieldDiffs.put("propertyType", Map.of("before", nvl(project.getPropertyType()), "after", request.getPropertyType()));
            project.setPropertyType(request.getPropertyType());
            updatedFields.add("propertyType");
        }
        if (request.getLocation() != null) {
            project.setLocation(request.getLocation());
            updatedFields.add("location");
        }
        if (request.getDeadline() != null && !Objects.equals(request.getDeadline(), project.getDeadline())) {
            fieldDiffs.put("deadline", Map.of("before", project.getDeadline() != null ? project.getDeadline().toString() : "", "after", request.getDeadline().toString()));
            project.setDeadline(request.getDeadline());
            updatedFields.add("deadline");
        }
        if (StringUtils.hasText(request.getStatus()) && !request.getStatus().equals(project.getStatus())) {
            fieldDiffs.put("status", Map.of("before", nvl(project.getStatus()), "after", request.getStatus()));
            project.setStatus(request.getStatus());
            updatedFields.add("status");
        }
        if (request.getThumbnailUrl() != null) {
            project.setThumbnailUrl(request.getThumbnailUrl());
            updatedFields.add("thumbnailUrl");
        }
        if (request.getMetadata() != null) {
            if (project.getMetadata() == null) project.setMetadata(new HashMap<>());
            project.getMetadata().putAll(request.getMetadata());
            updatedFields.add("metadata");
        }
        if (request.getAgreement() != null) {
            updatedFields.add("agreement");
        }

        project = projectRepository.save(project);

        Map<String, Object> logMeta = new LinkedHashMap<>();
        logMeta.put("updatedFields", updatedFields);
        if (!fieldDiffs.isEmpty()) logMeta.put("diff", fieldDiffs);
        if (!agreementDiff.isEmpty()) logMeta.put("agreementDiff", agreementDiff);

        logActivity(user.getId(), user.getName(), project, "PROJECT_UPDATED", "PROJECT", project.getId(), logMeta);
        return project;
    }

    @Override
    public Project lockAgreement(User user, String projectId) {
        ObjectIdValidator.requireValid(projectId, "Invalid project ID format");
        Project project = projectRepository.findById(projectId)
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, project.getWorkspaceId(), "project");

        String userId = user.getId();
        boolean isOwner = Objects.equals(project.getOwnerId(), userId)
            || (StringUtils.hasText(user.getOrganizationId()) && Objects.equals(project.getOrganizationId(), user.getOrganizationId()));
        boolean isStaff = Roles.ADMIN.equals(user.getRole()) || Roles.PROJECT_MANAGER.equals(user.getRole());

        if (!isOwner && !isStaff) {
            throw new ForbiddenException("Access denied: Only project owners or studio managers can lock the agreement");
        }

        Project.Agreement cur = project.getAgreement();
        if (cur != null && cur.getLockedAt() != null
            && (!Roles.FIRM_OWNER.equals(user.getRole()) || Boolean.TRUE.equals(cur.getClientAccepted()))) {
            throw new BadRequestException("Project agreement is already locked");
        }

        Project.Agreement base = normalizeAgreement(Collections.emptyMap(), cur);
        if (base == null) {
            base = Project.Agreement.builder().build();
        }

        Instant now = Instant.now();
        String actorName = StringUtils.hasText(user.getName()) ? user.getName() : (isOwner ? "Client Owner" : "Studio Manager");
        Instant previousLockedAt = cur != null ? cur.getLockedAt() : null;
        boolean previousClientAccepted = cur != null && Boolean.TRUE.equals(cur.getClientAccepted());

        base.setAgreedAt(base.getAgreedAt() != null ? base.getAgreedAt() : now);
        base.setLockedAt(previousLockedAt != null ? previousLockedAt : now);
        base.setLockedBy(cur != null && StringUtils.hasText(cur.getLockedBy()) ? cur.getLockedBy() : userId);
        base.setLockedByName(cur != null && StringUtils.hasText(cur.getLockedByName()) ? cur.getLockedByName() : actorName);
        base.setClientAccepted(isOwner || previousClientAccepted);
        base.setClientAcceptedAt(isOwner ? now : (cur != null ? cur.getClientAcceptedAt() : null));
        base.setClientAcceptedByName(isOwner ? actorName : (cur != null && cur.getClientAcceptedByName() != null ? cur.getClientAcceptedByName() : ""));

        project.setAgreement(base);
        project = projectRepository.save(project);

        Map<String, Object> diff = new LinkedHashMap<>();
        Map<String, Object> lockedDiff = new LinkedHashMap<>();
        lockedDiff.put("before", previousLockedAt);
        lockedDiff.put("after", base.getLockedAt());
        diff.put("lockedAt", lockedDiff);
        diff.put("clientAccepted", Map.of("before", previousClientAccepted, "after", Boolean.TRUE.equals(base.getClientAccepted())));

        logActivity(userId, actorName, project, isOwner ? "AGREEMENT_ACCEPTED" : "AGREEMENT_LOCKED", "PROJECT", project.getId(),
            Map.of("diff", diff, "lockedByName", base.getLockedByName(), "clientAcceptedByName", base.getClientAcceptedByName()));

        if (isOwner) {
            notificationService.notifyStaff(
                "STATUS_CHANGED",
                "Agreement Signed Off: " + project.getName(),
                actorName + " accepted and locked the commercial agreement for " + project.getName() + ".",
                project.getId(),
                project.getWorkspaceId() != null ? project.getWorkspaceId() : user.getWorkspaceId()
            );
        } else if (StringUtils.hasText(project.getOwnerId())) {
            notificationService.createNotification(
                project.getOwnerId(),
                "STATUS_CHANGED",
                "Agreement Baseline Locked: " + project.getName(),
                actorName + " locked the project scope baseline for " + project.getName() + ".",
                project.getId()
            );
        }

        return project;
    }

    @Override
    public Project submitProject(User user, String projectId) {
        ObjectIdValidator.requireValid(projectId, "Invalid project ID format");
        Project project = projectRepository.findById(projectId)
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, project.getWorkspaceId(), "project");

        boolean isOwner = Objects.equals(project.getOwnerId(), user.getId());
        boolean isSameOrg = StringUtils.hasText(user.getOrganizationId()) && Objects.equals(project.getOrganizationId(), user.getOrganizationId());
        boolean isFirstOwner = workspaceAccessHelper.isFirstFirmOwner(user, project.getOrganizationId(), project.getWorkspaceId());
        boolean isManager = Roles.PROJECT_MANAGER.equals(user.getRole());

        if (!isOwner && !isSameOrg && !isFirstOwner && !isManager && !Roles.ADMIN.equals(user.getRole())) {
            throw new ForbiddenException("Access denied: Only the firm owner or studio manager can submit this project");
        }

        if (!ProjectStatuses.DRAFT.equals(project.getStatus()) && !ProjectStatuses.AWAITING_INFORMATION.equals(project.getStatus())) {
            throw new BadRequestException("Cannot submit project: current status is '" + project.getStatus() + "'");
        }

        long serviceCount = serviceRequestRepository.countByProjectId(project.getId());
        if (serviceCount == 0) {
            throw new BadRequestException("Cannot submit project: At least one visualization service must be requested");
        }

        if (!ProjectStatuses.isValidTransition(project.getStatus(), ProjectStatuses.SUBMITTED)) {
            throw new BadRequestException("Invalid status transition from '" + project.getStatus() + "' to 'SUBMITTED'");
        }

        project.setStatus(ProjectStatuses.SUBMITTED);
        project = projectRepository.save(project);

        notificationService.notifyStaff(
            "PROJECT_SUBMITTED",
            "New Project Submitted: " + project.getName(),
            "Firm Owner submitted project brief (" + project.getProjectCode() + "). Ready for team assignment and production.",
            project.getId(),
            project.getWorkspaceId() != null ? project.getWorkspaceId() : user.getWorkspaceId()
        );

        logActivity(user.getId(), user.getName(), project, "PROJECT_SUBMITTED", "PROJECT", project.getId(),
            Map.of("projectCode", project.getProjectCode()));

        return project;
    }

    @Override
    public Project updateProjectStatus(User user, String projectId, UpdateProjectStatusRequest request) {
        ObjectIdValidator.requireValid(projectId, "Invalid project ID format");
        if (request == null || !StringUtils.hasText(request.getStatus())) {
            throw new BadRequestException("Target status is required");
        }

        Project project = projectRepository.findById(projectId)
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, project.getWorkspaceId(), "project");

        String userId = user.getId();
        boolean isOwner = Objects.equals(project.getOwnerId(), userId);
        boolean isSameOrg = StringUtils.hasText(user.getOrganizationId()) && Objects.equals(project.getOrganizationId(), user.getOrganizationId());
        boolean isStaff = Roles.ADMIN.equals(user.getRole()) || Roles.PROJECT_MANAGER.equals(user.getRole())
            || (Roles.FIRM_OWNER.equals(user.getRole()) && (isOwner || isSameOrg));

        if (!isStaff && !isOwner) {
            throw new ForbiddenException("Access denied: You do not have permission to update project status");
        }

        String targetStatus = request.getStatus();
        if (Roles.FIRM_OWNER.equals(user.getRole()) && STUDIO_ONLY_TARGET_STATUSES.contains(targetStatus)) {
            throw new ForbiddenException("Access denied: Clients cannot transition project status to '" + targetStatus + "'");
        }

        if (!ProjectStatuses.isValidTransition(project.getStatus(), targetStatus)) {
            throw new BadRequestException("Invalid status transition from '" + project.getStatus() + "' to '" + targetStatus + "'");
        }

        String previousStatus = project.getStatus();
        project.setStatus(targetStatus);
        String notes = request.getNotes();

        if (ProjectStatuses.AWAITING_INFORMATION.equals(targetStatus)) {
            if (!StringUtils.hasText(notes)) {
                throw new BadRequestException("Clarification notes explaining missing information are required");
            }
            project.setClarificationRequest(Project.ClarificationRequest.builder()
                .message(notes.trim())
                .requestedBy(userId)
                .requestedAt(Instant.now())
                .response("")
                .resolved(false)
                .build());

            notificationService.createNotification(
                project.getOwnerId(),
                "CLARIFICATION_REQUESTED",
                "Clarification Requested: " + project.getName(),
                notes.trim(),
                project.getId()
            );
        } else {
            if (project.getOwnerId() != null && !project.getOwnerId().equals(userId)) {
                String notesSuffix = StringUtils.hasText(notes) ? " Notes: " + notes : "";
                notificationService.createNotification(
                    project.getOwnerId(),
                    "STATUS_CHANGED",
                    "Status Updated: " + project.getName(),
                    "Project status has been updated to '" + targetStatus + "'." + notesSuffix,
                    project.getId()
                );
            }

            List<Assignment> assignments = assignmentRepository.findByProjectId(project.getId());
            for (Assignment a : assignments) {
                if (a.getAssignedTo() != null && !a.getAssignedTo().equals(userId)) {
                    notificationService.createNotification(
                        a.getAssignedTo(),
                        "STATUS_CHANGED",
                        "Project Status: " + project.getName(),
                        "Project " + project.getProjectCode() + " is now '" + targetStatus + "'.",
                        project.getId()
                    );
                }
            }
        }

        project = projectRepository.save(project);

        logActivity(userId, user.getName(), project,
            ProjectStatuses.AWAITING_INFORMATION.equals(targetStatus) ? "CLARIFICATION_REQUESTED" : "STATUS_UPDATED",
            "PROJECT", project.getId(),
            Map.of("from", previousStatus, "to", targetStatus, "notes", notes != null ? notes : ""));

        return project;
    }

    @Override
    public Project respondToClarification(User user, String projectId, RespondClarificationRequest request) {
        ObjectIdValidator.requireValid(projectId, "Invalid project ID format");
        if (request == null || !StringUtils.hasText(request.getResponseMessage())) {
            throw new BadRequestException("Response message is required");
        }

        Project project = projectRepository.findById(projectId)
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, project.getWorkspaceId(), "project");

        boolean isOwner = Objects.equals(project.getOwnerId(), user.getId());
        boolean isSameOrg = StringUtils.hasText(user.getOrganizationId()) && Objects.equals(project.getOrganizationId(), user.getOrganizationId());
        boolean isFirstOwner = workspaceAccessHelper.isFirstFirmOwner(user, project.getOrganizationId(), project.getWorkspaceId());

        if (!isOwner && !isSameOrg && !isFirstOwner && !Roles.ADMIN.equals(user.getRole())) {
            throw new ForbiddenException("Access denied: Only the firm owner can respond to clarification requests");
        }

        if (!ProjectStatuses.AWAITING_INFORMATION.equals(project.getStatus())) {
            throw new BadRequestException("Cannot respond to clarification: Project status is '" + project.getStatus() + "'");
        }

        Project.ClarificationRequest cr = project.getClarificationRequest() != null
            ? project.getClarificationRequest()
            : new Project.ClarificationRequest();
        cr.setResponse(request.getResponseMessage().trim());
        cr.setResolvedAt(Instant.now());
        cr.setResolved(true);
        project.setClarificationRequest(cr);
        project.setStatus(ProjectStatuses.SUBMITTED);

        project = projectRepository.save(project);

        String trimmedResp = request.getResponseMessage().trim();
        notificationService.notifyStaff(
            "STATUS_CHANGED",
            "Clarification Responded: " + project.getName(),
            "Firm Owner responded to clarification: \"" + trimmedResp.substring(0, Math.min(120, trimmedResp.length())) + "...\"",
            project.getId(),
            project.getWorkspaceId() != null ? project.getWorkspaceId() : user.getWorkspaceId()
        );

        logActivity(user.getId(), user.getName(), project, "CLARIFICATION_RESPONDED", "PROJECT", project.getId(),
            Map.of("response", trimmedResp));

        return project;
    }

    @Override
    public boolean deleteProject(User user, String projectId) {
        ObjectIdValidator.requireValid(projectId, "Invalid project ID format");
        Project project = projectRepository.findById(projectId)
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, project.getWorkspaceId(), "project");

        boolean isOwner = Objects.equals(project.getOwnerId(), user.getId());
        boolean isSameOrg = Roles.FIRM_OWNER.equals(user.getRole())
            && StringUtils.hasText(user.getOrganizationId())
            && Objects.equals(project.getOrganizationId(), user.getOrganizationId());
        boolean isFirstOwner = workspaceAccessHelper.isFirstFirmOwner(user, project.getOrganizationId(), project.getWorkspaceId());

        if (!isOwner && !isSameOrg && !isFirstOwner && !Roles.ADMIN.equals(user.getRole())) {
            throw new ForbiddenException("Access denied: You do not have permission to delete this project");
        }

        if (!ProjectStatuses.DRAFT.equals(project.getStatus()) && !Roles.ADMIN.equals(user.getRole()) && !isFirstOwner && !isOwner && !isSameOrg) {
            throw new BadRequestException("Cannot delete project in status '" + project.getStatus() + "'. Only DRAFT projects may be deleted.");
        }

        List<Asset> assets = assetRepository.findByProjectId(project.getId());
        for (Asset asset : assets) {
            storageService.deleteFile(asset.getStorageKey());
            if (StringUtils.hasText(asset.getThumbnailStorageKey())) {
                storageService.deleteFile(asset.getThumbnailStorageKey());
            }
            if (StringUtils.hasText(asset.getWatermarkedStorageKey())) {
                storageService.deleteFile(asset.getWatermarkedStorageKey());
            }
        }

        assetRepository.deleteByProjectId(project.getId());
        serviceRequestRepository.deleteByProjectId(project.getId());
        assignmentRepository.deleteByProjectId(project.getId());
        deliverableRepository.deleteByProjectId(project.getId());
        revisionRequestRepository.deleteByProjectId(project.getId());
        changeOrderRepository.deleteByProjectId(project.getId());
        commentRepository.deleteByProjectId(project.getId());
        clientInviteRepository.deleteByProjectId(project.getId());
        activityLogRepository.deleteByProjectId(project.getId());
        projectRepository.deleteById(project.getId());
        return true;
    }

    @Override
    public Map<String, Object> duplicateProject(User user, String projectId) {
        ObjectIdValidator.requireValid(projectId, "Invalid project ID format");
        Project original = projectRepository.findById(projectId)
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, original.getWorkspaceId(), "project");

        if (!Roles.FIRM_OWNER.equals(user.getRole()) && !Roles.ADMIN.equals(user.getRole())) {
            throw new ForbiddenException("Access denied: Only Firm Owners can create or duplicate projects");
        }

        boolean isOwner = Objects.equals(original.getOwnerId(), user.getId());
        boolean isSameOrg = Roles.FIRM_OWNER.equals(user.getRole())
            && StringUtils.hasText(user.getOrganizationId())
            && Objects.equals(original.getOrganizationId(), user.getOrganizationId());
        boolean isFirstOwner = workspaceAccessHelper.isFirstFirmOwner(user, original.getOrganizationId(), original.getWorkspaceId());

        if (!isOwner && !isSameOrg && !isFirstOwner && !Roles.ADMIN.equals(user.getRole())) {
            throw new ForbiddenException("Access denied: You do not have permission to duplicate this project");
        }

        Project.Agreement copiedAgreement = original.getAgreement() != null
            ? Project.Agreement.builder()
                .budget(original.getAgreement().getBudget())
                .currency(original.getAgreement().getCurrency())
                .agreedDeliverablesSummary(original.getAgreement().getAgreedDeliverablesSummary())
                .includedRevisionRounds(original.getAgreement().getIncludedRevisionRounds())
                .extraCameraAnglePrice(original.getAgreement().getExtraCameraAnglePrice())
                .majorChangePolicy(original.getAgreement().getMajorChangePolicy())
                .scopeRules(original.getAgreement().getScopeRules() != null ? new ArrayList<>(original.getAgreement().getScopeRules()) : new ArrayList<>())
                .clientName(original.getAgreement().getClientName())
                .agreedAt(original.getAgreement().getAgreedAt())
                .build()
            : new Project.Agreement();

        Project duplicated = Project.builder()
            .projectCode(generateProjectCode())
            .name(original.getName() + " (Copy)")
            .description(original.getDescription())
            .propertyType(original.getPropertyType())
            .location(original.getLocation())
            .ownerId(user.getId())
            .organizationId(original.getOrganizationId())
            .workspaceId(StringUtils.hasText(original.getWorkspaceId()) ? original.getWorkspaceId() : user.getWorkspaceId())
            .agreement(copiedAgreement)
            .status(ProjectStatuses.DRAFT)
            .thumbnailUrl(original.getThumbnailUrl() != null ? original.getThumbnailUrl() : "")
            .metadata(original.getMetadata() != null ? new HashMap<>(original.getMetadata()) : new HashMap<>())
            .build();

        duplicated = projectRepository.save(duplicated);

        logActivity(user.getId(), user.getName(), duplicated, "PROJECT_DUPLICATED", "PROJECT", duplicated.getId(),
            Map.of("originalProjectId", original.getId(), "originalName", original.getName()));

        return Map.of("project", duplicated);
    }

    @Override
    public Project updateThumbnail(User user, String projectId, String thumbnailUrl) {
        ObjectIdValidator.requireValid(projectId, "Invalid project ID format");
        Project project = projectRepository.findById(projectId)
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, project.getWorkspaceId(), "project");

        boolean isOwner = Objects.equals(project.getOwnerId(), user.getId());
        boolean isSameOrg = StringUtils.hasText(user.getOrganizationId()) && Objects.equals(project.getOrganizationId(), user.getOrganizationId());

        if (Roles.FIRM_OWNER.equals(user.getRole()) && !isOwner && !isSameOrg) {
            throw new ForbiddenException("Access denied: You do not have permission to update this project thumbnail");
        }
        if (Roles.VISUALIZATION_ARTIST.equals(user.getRole())) {
            boolean isAssigned = assignmentRepository.existsByProjectIdAndAssignedTo(project.getId(), user.getId());
            if (!isAssigned && !isSameOrg) {
                throw new ForbiddenException("Access denied: You are not assigned to this project");
            }
        }
        if (Roles.PROJECT_MANAGER.equals(user.getRole()) && StringUtils.hasText(user.getOrganizationId())
            && StringUtils.hasText(project.getOrganizationId()) && !isSameOrg) {
            throw new ForbiddenException("Access denied: Project belongs to another organization");
        }

        project.setThumbnailUrl(thumbnailUrl != null ? thumbnailUrl : "");
        return projectRepository.save(project);
    }

    @Override
    public Map<String, Object> generateReviewLink(User user, String projectId) {
        Project project = authorizeReviewLinkManager(user, projectId,
            "Access denied: Only studio managers, admins, or the project owner can manage client review links");

        boolean isRotation = StringUtils.hasText(project.getReviewToken());
        project.setReviewToken(randomHex(24));
        project.setReviewLinkEnabled(true);
        project.setReviewTokenCreatedAt(Instant.now());
        project = projectRepository.save(project);

        logActivity(user.getId(), user.getName(), project, isRotation ? "REVIEW_LINK_ROTATED" : "REVIEW_LINK_GENERATED",
            "PROJECT", project.getId(), Map.of("reviewLinkEnabled", true));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("reviewToken", project.getReviewToken());
        out.put("reviewLinkEnabled", true);
        out.put("reviewTokenCreatedAt", project.getReviewTokenCreatedAt());
        return out;
    }

    @Override
    public Map<String, Object> revokeReviewLink(User user, String projectId) {
        Project project = authorizeReviewLinkManager(user, projectId,
            "Access denied: Only studio managers, admins, or the project owner can revoke client review links");

        project.setReviewLinkEnabled(false);
        project = projectRepository.save(project);

        logActivity(user.getId(), user.getName(), project, "REVIEW_LINK_REVOKED",
            "PROJECT", project.getId(), Map.of("reviewLinkEnabled", false));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("reviewToken", project.getReviewToken());
        out.put("reviewLinkEnabled", false);
        out.put("reviewTokenCreatedAt", project.getReviewTokenCreatedAt());
        return out;
    }

    @Override
    public Map<String, Object> sendReviewLinkEmail(User user, String projectId, String recipientEmail, String message) {
        if (!StringUtils.hasText(recipientEmail) || !recipientEmail.contains("@")) {
            throw new BadRequestException("A valid recipient email address is required");
        }

        Project project = authorizeReviewLinkManager(user, projectId,
            "Access denied: You do not have permission to send client review links");

        if (!StringUtils.hasText(project.getReviewToken()) || !Boolean.TRUE.equals(project.getReviewLinkEnabled())) {
            if (!StringUtils.hasText(project.getReviewToken())) {
                project.setReviewToken(randomHex(24));
            }
            project.setReviewLinkEnabled(true);
            if (project.getReviewTokenCreatedAt() == null) {
                project.setReviewTokenCreatedAt(Instant.now());
            }
            project = projectRepository.save(project);
        }

        String reviewUrl = appProperties.getPrimaryClientUrl() + "/review/" + project.getReviewToken();
        String studioName = resolveStudioName(project.getWorkspaceId());
        String clientName = project.getAgreement() != null && StringUtils.hasText(project.getAgreement().getClientName())
            ? project.getAgreement().getClientName()
            : "Client";

        Map<String, Object> emailResult = emailService.sendReviewLinkEmail(
            recipientEmail.trim(),
            clientName,
            studioName,
            project.getName(),
            project.getProjectCode(),
            reviewUrl,
            message != null ? message.trim() : ""
        );

        logActivity(user.getId(), user.getName(), project, "REVIEW_LINK_EMAILED", "PROJECT", project.getId(),
            Map.of(
                "recipientEmail", recipientEmail.trim(),
                "sent", Boolean.TRUE.equals(emailResult.get("sent")),
                "simulated", Boolean.TRUE.equals(emailResult.get("simulated"))
            ));

        return Map.of(
            "reviewUrl", reviewUrl,
            "recipientEmail", recipientEmail.trim(),
            "emailResult", emailResult
        );
    }

    @Override
    public Map<String, Object> inviteExternalClient(User user, String projectId, String email, String clientName) {
        if (!StringUtils.hasText(email) || !email.trim().matches("^\\S+@\\S+\\.\\S+$")) {
            throw new BadRequestException("A valid client email address is required");
        }

        Project project = authorizeReviewLinkManager(user, projectId,
            "Access denied: You do not have permission to invite external clients");

        String normalizedEmail = email.trim().toLowerCase();
        String rawToken = randomHex(24);
        String tokenHash = sha256Hex(rawToken);
        String resolvedClientName = StringUtils.hasText(clientName)
            ? clientName.trim()
            : (project.getAgreement() != null && project.getAgreement().getClientName() != null
                ? project.getAgreement().getClientName().trim() : "");

        ClientInvite invite = clientInviteRepository.save(ClientInvite.builder()
            .workspaceId(StringUtils.hasText(project.getWorkspaceId()) ? project.getWorkspaceId() : user.getWorkspaceId())
            .projectId(project.getId())
            .email(normalizedEmail)
            .clientName(resolvedClientName)
            .tokenHash(tokenHash)
            .invitedBy(user.getId())
            .expiresAt(Instant.now().plus(7, ChronoUnit.DAYS))
            .build());

        String inviteUrl = appProperties.getPrimaryClientUrl() + "/register?clientInvite="
            + URLEncoder.encode(rawToken, StandardCharsets.UTF_8);
        String studioName = resolveStudioName(project.getWorkspaceId());

        Map<String, Object> emailResult = emailService.sendClientInviteEmail(
            normalizedEmail,
            StringUtils.hasText(invite.getClientName()) ? invite.getClientName() : "Client",
            studioName,
            project.getName(),
            project.getProjectCode(),
            inviteUrl,
            rawToken
        );

        logActivity(user.getId(), user.getName(), project, "CLIENT_INVITED", "PROJECT", project.getId(),
            Map.of("email", normalizedEmail, "inviteId", invite.getId()));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("inviteId", invite.getId());
        out.put("email", normalizedEmail);
        out.put("inviteUrl", inviteUrl);
        if (!appProperties.isProduction()) {
            out.put("inviteToken", rawToken);
        }
        out.put("emailResult", emailResult);
        return out;
    }

    @Override
    public InvoiceResult generateProjectInvoice(User user, String projectId) {
        if (Roles.VISUALIZATION_ARTIST.equals(user.getRole())) {
            throw new ForbiddenException("Access denied: Artists cannot access project commercial invoices");
        }
        getProjectById(user, projectId);
        Project project = projectRepository.findById(projectId)
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));
        List<ChangeOrder> changeOrders = changeOrderRepository.findByProjectIdOrderByCreatedAtDesc(project.getId());
        Workspace workspace = StringUtils.hasText(project.getWorkspaceId())
            ? workspaceRepository.findById(project.getWorkspaceId()).orElse(null) : null;
        String ownerName = StringUtils.hasText(project.getOwnerId())
            ? populateHelper.findUsersMap(Set.of(project.getOwnerId())).get(project.getOwnerId()) != null
                ? populateHelper.findUsersMap(Set.of(project.getOwnerId())).get(project.getOwnerId()).getName()
                : "Client"
            : "Client";

        byte[] buffer = invoiceService.generateProjectInvoicePdf(project, changeOrders, workspace, ownerName);
        String filename = "invoice-" + (StringUtils.hasText(project.getProjectCode()) ? project.getProjectCode() : project.getId()) + ".pdf";
        return new InvoiceResult(buffer, filename);
    }

    private Project authorizeReviewLinkManager(User user, String projectId, String deniedMessage) {
        ObjectIdValidator.requireValid(projectId, "Invalid project ID format");
        Project project = projectRepository.findById(projectId)
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, project.getWorkspaceId(), "project");

        boolean isOwner = Objects.equals(project.getOwnerId(), user.getId());
        boolean isSameOrg = StringUtils.hasText(user.getOrganizationId()) && Objects.equals(project.getOrganizationId(), user.getOrganizationId());
        boolean isFirstOwner = workspaceAccessHelper.isFirstFirmOwner(user, project.getOrganizationId(), project.getWorkspaceId());
        boolean isStaff = Roles.PROJECT_MANAGER.equals(user.getRole()) || Roles.ADMIN.equals(user.getRole());

        if (!isOwner && !isSameOrg && !isFirstOwner && !isStaff) {
            throw new ForbiddenException(deniedMessage);
        }
        return project;
    }

    private void validateAgreementMap(Map<String, Object> agreement) {
        if (agreement == null) return;
        List<ValidationErrorItem> errors = new ArrayList<>();

        if (agreement.containsKey("budget") && agreement.get("budget") != null && !agreement.get("budget").toString().isBlank()) {
            try {
                double val = Double.parseDouble(agreement.get("budget").toString());
                if (val < 0) {
                    errors.add(new ValidationErrorItem("agreement.budget", "Agreement budget must be a non-negative number", agreement.get("budget")));
                }
            } catch (NumberFormatException ex) {
                errors.add(new ValidationErrorItem("agreement.budget", "Agreement budget must be a non-negative number", agreement.get("budget")));
            }
        }

        if (agreement.containsKey("currency") && agreement.get("currency") != null && !agreement.get("currency").toString().isBlank()) {
            String cur = agreement.get("currency").toString().trim().toUpperCase();
            if (!VALID_CURRENCIES.contains(cur)) {
                errors.add(new ValidationErrorItem("agreement.currency", "Agreement currency must be one of INR, USD, EUR, GBP, AED", agreement.get("currency")));
            }
        }

        if (agreement.containsKey("includedRevisionRounds") && agreement.get("includedRevisionRounds") != null
            && !agreement.get("includedRevisionRounds").toString().isBlank()) {
            try {
                int rounds = Integer.parseInt(agreement.get("includedRevisionRounds").toString());
                if (rounds < 0) {
                    errors.add(new ValidationErrorItem("agreement.includedRevisionRounds", "Included revision rounds must be a non-negative integer", agreement.get("includedRevisionRounds")));
                }
            } catch (NumberFormatException ex) {
                errors.add(new ValidationErrorItem("agreement.includedRevisionRounds", "Included revision rounds must be a non-negative integer", agreement.get("includedRevisionRounds")));
            }
        }

        if (agreement.containsKey("extraCameraAnglePrice") && agreement.get("extraCameraAnglePrice") != null
            && !agreement.get("extraCameraAnglePrice").toString().isBlank()) {
            try {
                double val = Double.parseDouble(agreement.get("extraCameraAnglePrice").toString());
                if (val < 0) {
                    errors.add(new ValidationErrorItem("agreement.extraCameraAnglePrice", "Extra camera angle price must be a non-negative number", agreement.get("extraCameraAnglePrice")));
                }
            } catch (NumberFormatException ex) {
                errors.add(new ValidationErrorItem("agreement.extraCameraAnglePrice", "Extra camera angle price must be a non-negative number", agreement.get("extraCameraAnglePrice")));
            }
        }

        if (!errors.isEmpty()) {
            throw new BadRequestException("Validation failed", errors);
        }
    }

    private Project.Agreement normalizeAgreement(Map<String, Object> raw, Project.Agreement base) {
        if (raw == null) return base;
        List<String> scopeRules = base != null && base.getScopeRules() != null ? new ArrayList<>(base.getScopeRules()) : new ArrayList<>();
        Object rawRules = raw.get("scopeRules");
        if (rawRules instanceof List<?> list) {
            scopeRules = list.stream().filter(Objects::nonNull).map(o -> o.toString().trim()).filter(s -> !s.isEmpty()).toList();
        } else if (rawRules instanceof String str) {
            scopeRules = Arrays.stream(str.split("\n")).map(String::trim).filter(s -> !s.isEmpty()).toList();
        }

        double budget = base != null && base.getBudget() != null ? base.getBudget() : 0.0;
        if (raw.containsKey("budget") && raw.get("budget") != null && !raw.get("budget").toString().isBlank()) {
            budget = Math.max(0.0, Double.parseDouble(raw.get("budget").toString()));
        }

        String summary = base != null && base.getAgreedDeliverablesSummary() != null ? base.getAgreedDeliverablesSummary() : "";
        if (raw.containsKey("agreedDeliverablesSummary") && raw.get("agreedDeliverablesSummary") != null) {
            summary = raw.get("agreedDeliverablesSummary").toString().trim();
        }

        String currency = base != null && StringUtils.hasText(base.getCurrency()) ? base.getCurrency() : "INR";
        if (raw.containsKey("currency") && raw.get("currency") != null && !raw.get("currency").toString().isBlank()) {
            currency = raw.get("currency").toString().trim().toUpperCase();
        }

        int includedRounds = base != null && base.getIncludedRevisionRounds() != null ? base.getIncludedRevisionRounds() : 2;
        if (raw.containsKey("includedRevisionRounds") && raw.get("includedRevisionRounds") != null && !raw.get("includedRevisionRounds").toString().isBlank()) {
            includedRounds = Math.max(0, Integer.parseInt(raw.get("includedRevisionRounds").toString()));
        }

        double extraAnglePrice = base != null && base.getExtraCameraAnglePrice() != null ? base.getExtraCameraAnglePrice() : 0.0;
        if (raw.containsKey("extraCameraAnglePrice") && raw.get("extraCameraAnglePrice") != null && !raw.get("extraCameraAnglePrice").toString().isBlank()) {
            extraAnglePrice = Math.max(0.0, Double.parseDouble(raw.get("extraCameraAnglePrice").toString()));
        }

        String policy = base != null && base.getMajorChangePolicy() != null ? base.getMajorChangePolicy() : "";
        if (raw.containsKey("majorChangePolicy") && raw.get("majorChangePolicy") != null) {
            policy = raw.get("majorChangePolicy").toString().trim();
        }

        String clientName = base != null && base.getClientName() != null ? base.getClientName() : "";
        if (raw.containsKey("clientName") && raw.get("clientName") != null) {
            clientName = raw.get("clientName").toString().trim();
        }

        Instant agreedAt = base != null ? base.getAgreedAt() : null;
        if (raw.containsKey("agreedAt")) {
            agreedAt = raw.get("agreedAt") != null && !raw.get("agreedAt").toString().isBlank()
                ? Instant.parse(raw.get("agreedAt").toString())
                : null;
        } else if (agreedAt == null && (budget > 0 || !summary.isEmpty())) {
            agreedAt = Instant.now();
        }

        return Project.Agreement.builder()
            .budget(budget)
            .currency(currency)
            .agreedDeliverablesSummary(summary)
            .includedRevisionRounds(includedRounds)
            .extraCameraAnglePrice(extraAnglePrice)
            .majorChangePolicy(policy)
            .scopeRules(scopeRules)
            .clientName(clientName)
            .agreedAt(agreedAt)
            .lockedAt(base != null ? base.getLockedAt() : null)
            .lockedBy(base != null ? base.getLockedBy() : null)
            .lockedByName(base != null && base.getLockedByName() != null ? base.getLockedByName() : "")
            .clientAccepted(base != null && Boolean.TRUE.equals(base.getClientAccepted()))
            .clientAcceptedAt(base != null ? base.getClientAcceptedAt() : null)
            .clientAcceptedByName(base != null && base.getClientAcceptedByName() != null ? base.getClientAcceptedByName() : "")
            .build();
    }

    private Map<String, Object> computeAgreementDiff(Project.Agreement before, Project.Agreement after) {
        Map<String, Object> diff = new LinkedHashMap<>();
        compareField(diff, "budget", before != null ? before.getBudget() : null, after != null ? after.getBudget() : null);
        compareField(diff, "currency", before != null ? before.getCurrency() : null, after != null ? after.getCurrency() : null);
        compareField(diff, "agreedDeliverablesSummary", before != null ? before.getAgreedDeliverablesSummary() : null, after != null ? after.getAgreedDeliverablesSummary() : null);
        compareField(diff, "includedRevisionRounds", before != null ? before.getIncludedRevisionRounds() : null, after != null ? after.getIncludedRevisionRounds() : null);
        compareField(diff, "extraCameraAnglePrice", before != null ? before.getExtraCameraAnglePrice() : null, after != null ? after.getExtraCameraAnglePrice() : null);
        compareField(diff, "majorChangePolicy", before != null ? before.getMajorChangePolicy() : null, after != null ? after.getMajorChangePolicy() : null);
        compareField(diff, "scopeRules", before != null ? before.getScopeRules() : null, after != null ? after.getScopeRules() : null);
        compareField(diff, "clientName", before != null ? before.getClientName() : null, after != null ? after.getClientName() : null);
        return diff;
    }

    private void compareField(Map<String, Object> diff, String key, Object before, Object after) {
        if (!Objects.equals(before, after)) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("before", before);
            entry.put("after", after);
            diff.put(key, entry);
        }
    }

    private Map<String, Object> toProjectMap(Project p, User owner, Organization org, boolean redactForArtist) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("_id", p.getId());
        m.put("id", p.getId());
        m.put("projectCode", p.getProjectCode());
        m.put("name", p.getName());
        m.put("description", p.getDescription());
        m.put("propertyType", p.getPropertyType());
        m.put("location", p.getLocation());
        if (owner != null) {
            Map<String, Object> om = new LinkedHashMap<>();
            om.put("_id", owner.getId());
            om.put("id", owner.getId());
            om.put("name", owner.getName());
            om.put("email", owner.getEmail());
            om.put("organization", owner.getOrganization());
            om.put("organizationId", owner.getOrganizationId());
            m.put("ownerId", om);
        } else {
            m.put("ownerId", p.getOwnerId());
        }
        m.put("organizationId", org != null ? populateHelper.orgSummary(org) : p.getOrganizationId());
        m.put("workspaceId", p.getWorkspaceId());
        m.put("invitedClientIds", p.getInvitedClientIds());

        if (redactForArtist) {
            if (p.getAgreement() != null) {
                Map<String, Object> safeAg = new LinkedHashMap<>();
                safeAg.put("agreedDeliverablesSummary", nvl(p.getAgreement().getAgreedDeliverablesSummary()));
                safeAg.put("majorChangePolicy", nvl(p.getAgreement().getMajorChangePolicy()));
                safeAg.put("scopeRules", p.getAgreement().getScopeRules() != null ? p.getAgreement().getScopeRules() : List.of());
                m.put("agreement", safeAg);
            }
        } else {
            m.put("agreement", p.getAgreement());
            m.put("reviewToken", p.getReviewToken());
            m.put("reviewLinkEnabled", p.getReviewLinkEnabled());
            m.put("reviewTokenCreatedAt", p.getReviewTokenCreatedAt());
        }

        m.put("status", p.getStatus());
        m.put("deadline", p.getDeadline());
        m.put("thumbnailUrl", p.getThumbnailUrl());
        m.put("clarificationRequest", p.getClarificationRequest());
        m.put("metadata", p.getMetadata());
        m.put("createdAt", p.getCreatedAt());
        m.put("updatedAt", p.getUpdatedAt());
        return m;
    }

    private String resolveStudioName(String workspaceId) {
        if (!StringUtils.hasText(workspaceId)) return "Archvizon Studio";
        return workspaceRepository.findById(workspaceId).map(ws -> {
            if (ws.getBranding() != null && StringUtils.hasText(ws.getBranding().getBrandName())) {
                return ws.getBranding().getBrandName();
            }
            return StringUtils.hasText(ws.getName()) ? ws.getName() : "Archvizon Studio";
        }).orElse("Archvizon Studio");
    }

    private Object toIdVal(String id) {
        return ObjectId.isValid(id) ? new ObjectId(id) : id;
    }

    private String generateProjectCode() {
        String timestamp = Long.toString(System.currentTimeMillis(), 36).toUpperCase();
        int random = 1000 + secureRandom.nextInt(9000);
        return "AV-" + timestamp + "-" + random;
    }

    private List<CreateProjectRequest.ServiceItemDto> createDefaultServicesFromTemplate(String template) {
        if ("STAGING".equalsIgnoreCase(template)) {
            return List.of(CreateProjectRequest.ServiceItemDto.builder()
                .serviceType("VIRTUAL_STAGING")
                .requirements(Map.of("roomType", "LIVING_ROOM"))
                .stylePreferences(Map.of("designStyle", "MODERN"))
                .build());
        } else if ("WALKTHROUGH".equalsIgnoreCase(template)) {
            return List.of(CreateProjectRequest.ServiceItemDto.builder()
                .serviceType("VIRTUAL_WALKTHROUGH")
                .requirements(Map.of("expectedOutputType", "INTERACTIVE_3D"))
                .build());
        }
        return List.of(CreateProjectRequest.ServiceItemDto.builder()
            .serviceType("CGI_RENDERING")
            .requirements(Map.of("cameraViews", List.of("INTERIOR")))
            .build());
    }

    private ServiceRequest.Requirements buildRequirements(Map<String, Object> raw) {
        ServiceRequest.Requirements reqs = new ServiceRequest.Requirements();
        if (raw == null) return reqs;
        if (raw.get("roomType") != null) reqs.setRoomTypes(List.of(raw.get("roomType").toString()));
        if (raw.get("roomTypes") instanceof List<?> list) reqs.setRoomTypes(list.stream().map(Object::toString).toList());
        if (raw.get("viewTypes") instanceof List<?> list) reqs.setViewTypes(list.stream().map(Object::toString).toList());
        if (raw.get("dayNight") != null) reqs.setDayNight(raw.get("dayNight").toString());
        if (raw.get("furnitureStyle") != null) reqs.setFurnitureStyle(raw.get("furnitureStyle").toString());
        if (raw.get("colorPalette") != null) reqs.setColorPalette(raw.get("colorPalette").toString());
        if (raw.get("expectedOutputType") != null) reqs.setWalkthroughType(raw.get("expectedOutputType").toString());
        if (raw.get("walkthroughType") != null) reqs.setWalkthroughType(raw.get("walkthroughType").toString());
        if (raw.get("notes") != null) reqs.setNotes(raw.get("notes").toString());
        return reqs;
    }

    private ServiceRequest.StylePreferences buildStylePreferences(Map<String, Object> raw) {
        ServiceRequest.StylePreferences sp = new ServiceRequest.StylePreferences();
        if (raw == null) return sp;
        if (raw.get("references") instanceof List<?> list) sp.setReferences(list.stream().map(Object::toString).toList());
        if (raw.get("notes") != null) sp.setNotes(raw.get("notes").toString());
        return sp;
    }

    private ServiceRequest.OutputSpecifications buildOutputSpecifications(Map<String, Object> raw) {
        ServiceRequest.OutputSpecifications os = new ServiceRequest.OutputSpecifications();
        if (raw == null) return os;
        if (raw.get("resolution") != null) os.setResolution(raw.get("resolution").toString());
        if (raw.get("aspectRatio") != null) os.setAspectRatio(raw.get("aspectRatio").toString());
        if (raw.get("formats") instanceof List<?> list) os.setFormats(list.stream().map(Object::toString).toList());
        return os;
    }

    private void logActivity(
        String actorId, String actorName, Project project, String action, String entityType, String entityId, Map<String, Object> metadata
    ) {
        activityLogRepository.save(ActivityLog.builder()
            .actorId(actorId)
            .actorName(actorName != null ? actorName : "")
            .projectId(project.getId())
            .workspaceId(project.getWorkspaceId())
            .action(action)
            .entityType(entityType)
            .entityId(entityId)
            .metadata(metadata != null ? metadata : Collections.emptyMap())
            .build());
    }

    private String randomHex(int numBytes) {
        byte[] bytes = new byte[numBytes];
        secureRandom.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }
    }

    private String nvl(String s) {
        return s != null ? s : "";
    }
}
