package com.archvizon.service.impl;

import com.archvizon.constant.ProjectStatuses;
import com.archvizon.constant.Roles;
import com.archvizon.dto.request.AssignMemberRequest;
import com.archvizon.entity.ActivityLog;
import com.archvizon.entity.Assignment;
import com.archvizon.entity.Project;
import com.archvizon.entity.User;
import com.archvizon.exception.BadRequestException;
import com.archvizon.exception.ConflictException;
import com.archvizon.exception.ForbiddenException;
import com.archvizon.exception.ResourceNotFoundException;
import com.archvizon.repository.*;
import com.archvizon.service.interfaces.AssignmentService;
import com.archvizon.service.interfaces.NotificationService;
import com.archvizon.util.ObjectIdValidator;
import com.archvizon.util.PopulateHelper;
import com.archvizon.util.WorkspaceAccessHelper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class AssignmentServiceImpl implements AssignmentService {

    private final AssignmentRepository assignmentRepository;
    private final ProjectRepository projectRepository;
    private final ServiceRequestRepository serviceRequestRepository;
    private final UserRepository userRepository;
    private final ActivityLogRepository activityLogRepository;
    private final NotificationService notificationService;
    private final WorkspaceAccessHelper workspaceAccessHelper;
    private final PopulateHelper populateHelper;

    private boolean canManageProjectTeam(User user, Project project) {
        if (Roles.ADMIN.equals(user.getRole()) || Roles.PROJECT_MANAGER.equals(user.getRole())) {
            return true;
        }
        if (Roles.FIRM_OWNER.equals(user.getRole())) {
            boolean isProjectOwner = Objects.equals(project.getOwnerId(), user.getId());
            boolean isSameOrg = StringUtils.hasText(user.getOrganizationId())
                && Objects.equals(user.getOrganizationId(), project.getOrganizationId());
            return isProjectOwner || isSameOrg;
        }
        return false;
    }

    @Override
    public List<Map<String, Object>> getProjectAssignments(User user, String projectId) {
        ObjectIdValidator.requireValid(projectId, "Invalid project ID format");
        Project project = projectRepository.findById(projectId)
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, project.getWorkspaceId(), "project");

        boolean isSameOrg = StringUtils.hasText(user.getOrganizationId())
            && Objects.equals(user.getOrganizationId(), project.getOrganizationId());

        if (Roles.FIRM_OWNER.equals(user.getRole()) && !Objects.equals(project.getOwnerId(), user.getId()) && !isSameOrg) {
            throw new ForbiddenException("Access denied: You do not have permission to view assignments for this project");
        }

        if (Roles.VISUALIZATION_ARTIST.equals(user.getRole())) {
            if (!assignmentRepository.existsByProjectIdAndAssignedTo(projectId, user.getId())) {
                throw new ForbiddenException("Access denied: You are not assigned to this project");
            }
        }

        List<Assignment> list = assignmentRepository.findByProjectIdOrderByCreatedAtDesc(projectId);
        return populateHelper.populateAssignments(list);
    }

    @Override
    public Map<String, Object> assignTeamMember(User user, String projectId, AssignMemberRequest request) {
        ObjectIdValidator.requireValid(projectId, "Invalid project ID format");
        if (request == null || !ObjectIdValidator.isValid(request.getAssignedTo())) {
            throw new BadRequestException("Valid assignee user ID is required");
        }

        Project project = projectRepository.findById(projectId)
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, project.getWorkspaceId(), "project");

        if (!canManageProjectTeam(user, project)) {
            throw new ForbiddenException("Access denied: Only firm owners, project managers, or admins can assign team members");
        }

        User targetUser = userRepository.findById(request.getAssignedTo())
            .orElseThrow(() -> new ResourceNotFoundException("Assignee user not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, targetUser.getWorkspaceId(), "user");

        if (!Roles.VISUALIZATION_ARTIST.equals(targetUser.getRole()) && !Roles.PROJECT_MANAGER.equals(targetUser.getRole())) {
            throw new BadRequestException("Only visualization artists or project managers can be assigned to projects");
        }

        String finalRole = StringUtils.hasText(request.getRoleOnProject()) ? request.getRoleOnProject() : targetUser.getRole();

        String serviceRequestId = null;
        if (StringUtils.hasText(request.getServiceRequestId())) {
            ObjectIdValidator.requireValid(request.getServiceRequestId(), "Invalid service request ID format");
            serviceRequestRepository.findByIdAndProjectId(request.getServiceRequestId(), projectId)
                .orElseThrow(() -> new BadRequestException("Service request does not belong to this project"));
            serviceRequestId = request.getServiceRequestId();
        }

        if (assignmentRepository.findByProjectIdAndAssignedToAndServiceRequestId(projectId, targetUser.getId(), serviceRequestId).isPresent()) {
            throw new ConflictException("User is already assigned to this project" + (serviceRequestId != null ? " service" : ""));
        }

        Assignment assignment = Assignment.builder()
            .projectId(projectId)
            .serviceRequestId(serviceRequestId)
            .assignedTo(targetUser.getId())
            .assignedBy(user.getId())
            .roleOnProject(finalRole)
            .notes(request.getNotes() != null ? request.getNotes().trim() : "")
            .assignedAt(Instant.now())
            .build();

        assignment = assignmentRepository.save(assignment);

        if (ProjectStatuses.SUBMITTED.equals(project.getStatus()) || ProjectStatuses.UNDER_REVIEW.equals(project.getStatus())) {
            String prevStatus = project.getStatus();
            project.setStatus(ProjectStatuses.ASSIGNED);
            projectRepository.save(project);

            logActivity(user.getId(), project, "STATUS_UPDATED", "PROJECT", projectId,
                Map.of("previousStatus", prevStatus, "newStatus", ProjectStatuses.ASSIGNED, "reason", "Team member assigned"));
        }

        notificationService.createNotification(
            targetUser.getId(),
            "PROJECT_ASSIGNED",
            "Assigned to " + project.getName(),
            "You have been assigned as " + finalRole + " on project " + project.getProjectCode() + ". "
                + (StringUtils.hasText(request.getNotes()) ? "Notes: " + request.getNotes() : ""),
            project.getId()
        );

        String roleLabel = Roles.PROJECT_MANAGER.equals(finalRole) ? "project manager" : "visualization artist";
        if (StringUtils.hasText(project.getOwnerId()) && !project.getOwnerId().equals(user.getId())) {
            notificationService.createNotification(
                project.getOwnerId(),
                "PROJECT_ASSIGNED",
                "Team Assigned: " + project.getName(),
                "A " + roleLabel + " (" + targetUser.getName() + ") has been assigned to your project.",
                project.getId()
            );
        }

        logActivity(user.getId(), project, "TEAM_ASSIGNED", "ASSIGNMENT", assignment.getId(),
            Map.of(
                "assignedToName", targetUser.getName(),
                "assignedToEmail", targetUser.getEmail(),
                "roleOnProject", finalRole,
                "notes", request.getNotes() != null ? request.getNotes() : ""
            ));

        List<Map<String, Object>> populated = populateHelper.populateAssignments(List.of(assignment));
        return populated.get(0);
    }

    @Override
    public boolean removeAssignment(User user, String projectId, String assignmentId) {
        ObjectIdValidator.requireValid(projectId, "Invalid ID format");
        ObjectIdValidator.requireValid(assignmentId, "Invalid ID format");

        Assignment assignment = assignmentRepository.findByIdAndProjectId(assignmentId, projectId)
            .orElseThrow(() -> new ResourceNotFoundException("Assignment not found"));

        Project project = projectRepository.findById(projectId)
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, project.getWorkspaceId(), "project");

        if (!canManageProjectTeam(user, project)) {
            throw new ForbiddenException("Access denied: Only firm owners, project managers, or admins can remove team members");
        }

        String unassignedName = "";
        if (StringUtils.hasText(assignment.getAssignedTo())) {
            unassignedName = userRepository.findById(assignment.getAssignedTo()).map(User::getName).orElse("");
        }

        assignmentRepository.deleteById(assignmentId);

        logActivity(user.getId(), project, "ASSIGNMENT_REMOVED", "ASSIGNMENT", assignmentId,
            Map.of("unassignedUserName", unassignedName, "roleOnProject", assignment.getRoleOnProject()));

        return true;
    }

    private void logActivity(String actorId, Project project, String action, String entityType, String entityId, Map<String, Object> metadata) {
        activityLogRepository.save(ActivityLog.builder()
            .actorId(actorId)
            .projectId(project.getId())
            .workspaceId(project.getWorkspaceId())
            .action(action)
            .entityType(entityType)
            .entityId(entityId)
            .metadata(metadata != null ? metadata : Collections.emptyMap())
            .build());
    }
}
