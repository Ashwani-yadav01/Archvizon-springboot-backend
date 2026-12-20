package com.archvizon.service.impl;

import com.archvizon.constant.ProjectStatuses;
import com.archvizon.constant.Roles;
import com.archvizon.entity.Assignment;
import com.archvizon.entity.Deliverable;
import com.archvizon.entity.Project;
import com.archvizon.entity.ServiceRequest;
import com.archvizon.entity.User;
import com.archvizon.repository.AssignmentRepository;
import com.archvizon.repository.DeliverableRepository;
import com.archvizon.repository.ProjectRepository;
import com.archvizon.repository.RevisionRequestRepository;
import com.archvizon.repository.ServiceRequestRepository;
import com.archvizon.repository.UserRepository;
import com.archvizon.security.UserPrincipal;
import com.archvizon.service.interfaces.AnalyticsService;
import com.archvizon.util.PopulateHelper;
import com.archvizon.util.RevisionHelper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
@RequiredArgsConstructor
public class AnalyticsServiceImpl implements AnalyticsService {

    private final ProjectRepository projectRepository;
    private final DeliverableRepository deliverableRepository;
    private final RevisionRequestRepository revisionRequestRepository;
    private final ServiceRequestRepository serviceRequestRepository;
    private final AssignmentRepository assignmentRepository;
    private final UserRepository userRepository;
    private final PopulateHelper populateHelper;

    private List<Project> getScopedProjects(UserPrincipal principal) {
        String role = principal.getRole();
        String userId = principal.getId();
        String workspaceId = principal.getWorkspaceId();
        String orgId = principal.getOrganizationId();
        boolean isStaff = Roles.ADMIN.equals(role) || Roles.PROJECT_MANAGER.equals(role);

        List<Project> candidates = workspaceId != null
            ? projectRepository.findByWorkspaceId(workspaceId)
            : projectRepository.findAll();

        if (Roles.VISUALIZATION_ARTIST.equals(role)) {
            Set<String> assignedIds = new HashSet<>();
            for (Assignment a : assignmentRepository.findByAssignedTo(userId)) {
                if (a.getProjectId() != null) assignedIds.add(a.getProjectId());
            }
            return candidates.stream().filter(p -> assignedIds.contains(p.getId())).toList();
        }
        if (!isStaff) {
            return candidates.stream()
                .filter(p -> userId.equals(p.getOwnerId()) || (orgId != null && orgId.equals(p.getOrganizationId())))
                .toList();
        }
        return candidates;
    }

    @Override
    public Map<String, Object> getOverviewMetrics(UserPrincipal principal) {
        boolean isStaff = Roles.ADMIN.equals(principal.getRole()) || Roles.PROJECT_MANAGER.equals(principal.getRole());
        List<Project> projects = getScopedProjects(principal);
        List<String> projectIds = projects.stream().map(Project::getId).toList();

        int totalProjects = projects.size();
        int activeProjects = (int) projects.stream()
            .filter(p -> !ProjectStatuses.COMPLETED.equals(p.getStatus()) && !ProjectStatuses.CANCELLED.equals(p.getStatus()))
            .count();
        int completedProjects = (int) projects.stream()
            .filter(p -> ProjectStatuses.COMPLETED.equals(p.getStatus()))
            .count();

        boolean unrestrictedStaff = isStaff && principal.getWorkspaceId() == null;
        List<Deliverable> allDeliverables = unrestrictedStaff
            ? deliverableRepository.findAll()
            : (projectIds.isEmpty() ? List.of() : deliverableRepository.findByProjectIdIn(projectIds));
        long totalRevisions = unrestrictedStaff
            ? revisionRequestRepository.count()
            : (projectIds.isEmpty() ? 0L : revisionRequestRepository.countByProjectIdIn(projectIds));

        List<Deliverable> latestDeliverables = RevisionHelper.getLatestDeliverablePerTrack(allDeliverables);
        int totalDeliverables = latestDeliverables.size();
        int approvedDeliverables = (int) latestDeliverables.stream()
            .filter(d -> "APPROVED".equals(d.getReviewStatus()))
            .count();

        int approvalRate = totalDeliverables > 0
            ? (int) Math.round(((double) approvedDeliverables / totalDeliverables) * 100.0)
            : 100;

        List<Project> completedList = projects.stream()
            .filter(p -> ProjectStatuses.COMPLETED.equals(p.getStatus()))
            .toList();
        double avgTurnaroundDays = 0.0;
        if (!completedList.isEmpty()) {
            long totalMs = 0L;
            for (Project p : completedList) {
                if (p.getCreatedAt() != null && p.getUpdatedAt() != null) {
                    totalMs += Math.max(0L, Duration.between(p.getCreatedAt(), p.getUpdatedAt()).toMillis());
                }
            }
            avgTurnaroundDays = Math.round(((double) totalMs / (completedList.size() * 86400000.0)) * 10.0) / 10.0;
        }

        Map<String, Object> overview = new LinkedHashMap<>();
        overview.put("totalProjects", totalProjects);
        overview.put("activeProjects", activeProjects);
        overview.put("completedProjects", completedProjects);
        overview.put("totalDeliverables", totalDeliverables);
        overview.put("approvedDeliverables", approvedDeliverables);
        overview.put("totalRevisions", totalRevisions);
        overview.put("approvalRate", approvalRate);
        overview.put("avgTurnaroundDays", avgTurnaroundDays);
        return overview;
    }

    @Override
    public Map<String, Integer> getStatusDistribution(UserPrincipal principal) {
        List<Project> projects = getScopedProjects(principal);

        Map<String, Integer> distribution = new LinkedHashMap<>();
        for (String status : ProjectStatuses.ALL_STATUSES) {
            distribution.put(status, 0);
        }

        for (Project p : projects) {
            if (p.getStatus() != null && distribution.containsKey(p.getStatus())) {
                distribution.put(p.getStatus(), distribution.get(p.getStatus()) + 1);
            }
        }
        return distribution;
    }

    @Override
    public Map<String, Integer> getServiceDemand(UserPrincipal principal) {
        boolean isStaff = Roles.ADMIN.equals(principal.getRole()) || Roles.PROJECT_MANAGER.equals(principal.getRole());
        List<ServiceRequest> services;
        if (!isStaff || principal.getWorkspaceId() != null) {
            List<Project> scoped = getScopedProjects(principal);
            List<String> projectIds = scoped.stream().map(Project::getId).toList();
            services = projectIds.isEmpty() ? List.of() : serviceRequestRepository.findByProjectIdIn(projectIds);
        } else {
            services = serviceRequestRepository.findAll();
        }

        Map<String, Integer> breakdown = new LinkedHashMap<>();
        breakdown.put("CGI_RENDERING", 0);
        breakdown.put("VIRTUAL_STAGING", 0);
        breakdown.put("VIRTUAL_WALKTHROUGH", 0);

        for (ServiceRequest sr : services) {
            if (sr.getServiceType() != null && breakdown.containsKey(sr.getServiceType())) {
                breakdown.put(sr.getServiceType(), breakdown.get(sr.getServiceType()) + 1);
            }
        }
        return breakdown;
    }

    @Override
    public List<Map<String, Object>> getArtistVelocity(UserPrincipal principal) {
        if (!Roles.ADMIN.equals(principal.getRole()) && !Roles.PROJECT_MANAGER.equals(principal.getRole())) {
            return List.of();
        }

        String workspaceId = principal.getWorkspaceId();
        List<User> artists = workspaceId != null
            ? userRepository.findByRoleAndAccountStatusAndWorkspaceId(Roles.VISUALIZATION_ARTIST, "ACTIVE", workspaceId)
            : userRepository.findByRoleAndAccountStatus(Roles.VISUALIZATION_ARTIST, "ACTIVE");

        List<String> workspaceProjectIds = workspaceId != null
            ? projectRepository.findByWorkspaceId(workspaceId).stream().map(Project::getId).toList()
            : null;

        List<Map<String, Object>> velocityReport = new ArrayList<>();
        for (User artist : artists) {
            long assignedProjects;
            long deliverablesUploaded;
            long revisionsResponded;

            if (workspaceProjectIds != null) {
                if (workspaceProjectIds.isEmpty()) {
                    assignedProjects = 0;
                    deliverablesUploaded = 0;
                    revisionsResponded = 0;
                } else {
                    assignedProjects = assignmentRepository.countByAssignedToAndProjectIdIn(artist.getId(), workspaceProjectIds);
                    deliverablesUploaded = deliverableRepository.countByUploadedByAndProjectIdIn(artist.getId(), workspaceProjectIds);
                    revisionsResponded = revisionRequestRepository.countByResponseRespondedByAndProjectIdIn(artist.getId(), workspaceProjectIds);
                }
            } else {
                assignedProjects = assignmentRepository.countByAssignedTo(artist.getId());
                deliverablesUploaded = deliverableRepository.countByUploadedBy(artist.getId());
                revisionsResponded = revisionRequestRepository.countByResponseRespondedBy(artist.getId());
            }

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("artistId", artist.getId());
            item.put("name", artist.getName());
            item.put("email", artist.getEmail());
            item.put("assignedProjects", assignedProjects);
            item.put("deliverablesUploaded", deliverablesUploaded);
            item.put("revisionsResponded", revisionsResponded);
            velocityReport.add(item);
        }
        return velocityReport;
    }

    @Override
    public Map<String, Object> getDeadlineRisks(UserPrincipal principal) {
        List<Project> activeProjects = getScopedProjects(principal).stream()
            .filter(p -> !ProjectStatuses.COMPLETED.equals(p.getStatus()) && !ProjectStatuses.CANCELLED.equals(p.getStatus()))
            .toList();

        Set<String> ownerIds = new HashSet<>();
        for (Project p : activeProjects) {
            if (p.getOwnerId() != null) ownerIds.add(p.getOwnerId());
        }
        Map<String, User> ownerMap = new HashMap<>();
        if (!ownerIds.isEmpty()) {
            userRepository.findAllById(ownerIds).forEach(u -> ownerMap.put(u.getId(), u));
        }

        Instant now = Instant.now();
        Instant threeDaysFromNow = now.plus(3, ChronoUnit.DAYS);

        List<Map<String, Object>> overdue = new ArrayList<>();
        List<Map<String, Object>> approaching = new ArrayList<>();
        List<Map<String, Object>> blocked = new ArrayList<>();

        for (Project p : activeProjects) {
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("_id", p.getId());
            summary.put("id", p.getId());
            summary.put("name", p.getName());
            summary.put("projectCode", p.getProjectCode());
            summary.put("deadline", p.getDeadline());
            summary.put("status", p.getStatus());
            summary.put("clarificationRequest", p.getClarificationRequest());
            summary.put("ownerId", p.getOwnerId() != null ? populateHelper.userSummary(ownerMap.get(p.getOwnerId()), false, false) : null);

            if (p.getDeadline() != null) {
                if (p.getDeadline().isBefore(now)) {
                    overdue.add(summary);
                } else if (!p.getDeadline().isAfter(threeDaysFromNow)) {
                    approaching.add(summary);
                }
            }
            if (ProjectStatuses.AWAITING_INFORMATION.equals(p.getStatus())) {
                blocked.add(summary);
            }
        }

        Map<String, Object> risks = new LinkedHashMap<>();
        risks.put("overdueCount", overdue.size());
        risks.put("approachingCount", approaching.size());
        risks.put("blockedCount", blocked.size());
        risks.put("overdueProjects", overdue);
        risks.put("approachingProjects", approaching);
        risks.put("blockedProjects", blocked);
        return risks;
    }
}
