package com.archvizon.service.impl;

import com.archvizon.constant.Roles;
import com.archvizon.dto.request.AddCommentRequest;
import com.archvizon.entity.ActivityLog;
import com.archvizon.entity.Assignment;
import com.archvizon.entity.Comment;
import com.archvizon.entity.Deliverable;
import com.archvizon.entity.Project;
import com.archvizon.entity.User;
import com.archvizon.exception.BadRequestException;
import com.archvizon.exception.ForbiddenException;
import com.archvizon.exception.ResourceNotFoundException;
import com.archvizon.repository.ActivityLogRepository;
import com.archvizon.repository.AssignmentRepository;
import com.archvizon.repository.CommentRepository;
import com.archvizon.repository.DeliverableRepository;
import com.archvizon.repository.ProjectRepository;
import com.archvizon.service.interfaces.CommentService;
import com.archvizon.service.interfaces.NotificationService;
import com.archvizon.service.interfaces.RealtimeService;
import com.archvizon.util.ObjectIdValidator;
import com.archvizon.util.PopulateHelper;
import com.archvizon.util.WorkspaceAccessHelper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class CommentServiceImpl implements CommentService {

    private final CommentRepository commentRepository;
    private final ProjectRepository projectRepository;
    private final DeliverableRepository deliverableRepository;
    private final AssignmentRepository assignmentRepository;
    private final ActivityLogRepository activityLogRepository;
    private final NotificationService notificationService;
    private final RealtimeService realtimeService;
    private final WorkspaceAccessHelper workspaceAccessHelper;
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
    public List<Map<String, Object>> getProjectComments(User user, String projectId, String deliverableId) {
        Project project = verifyProjectAccess(user, projectId);
        boolean ownerOnly = Roles.FIRM_OWNER.equals(user.getRole());

        List<Comment> comments;
        if (ObjectIdValidator.isValid(deliverableId)) {
            comments = ownerOnly
                ? commentRepository.findByProjectIdAndDeliverableIdAndIsInternalFalseOrderByCreatedAtAsc(project.getId(), deliverableId)
                : commentRepository.findByProjectIdAndDeliverableIdOrderByCreatedAtAsc(project.getId(), deliverableId);
        } else {
            comments = ownerOnly
                ? commentRepository.findByProjectIdAndIsInternalFalseOrderByCreatedAtAsc(project.getId())
                : commentRepository.findByProjectIdOrderByCreatedAtAsc(project.getId());
        }

        return populateHelper.populateComments(comments);
    }

    @Override
    public Map<String, Object> addComment(User user, String projectId, AddCommentRequest request) {
        Project project = verifyProjectAccess(user, projectId);
        if (request == null || request.getMessage() == null || request.getMessage().isBlank()) {
            throw new BadRequestException("Comment message is required");
        }
        String trimmedMessage = request.getMessage().trim();

        boolean finalIsInternal = Boolean.TRUE.equals(request.getIsInternal());
        if (Roles.FIRM_OWNER.equals(user.getRole())) {
            finalIsInternal = false;
        }

        String validDeliverableId = null;
        String deliverableTitle = "";
        if (request.getDeliverableId() != null && !request.getDeliverableId().isBlank()) {
            String dId = ObjectIdValidator.requireValid(request.getDeliverableId(), "Invalid deliverable ID format");
            Deliverable deliv = deliverableRepository.findById(dId)
                .filter(d -> project.getId().equals(d.getProjectId()))
                .orElseThrow(() -> new BadRequestException("Deliverable does not belong to this project"));
            validDeliverableId = deliv.getId();
            deliverableTitle = deliv.getTitle() != null ? deliv.getTitle() : "";
        }

        String workspaceId = project.getWorkspaceId() != null ? project.getWorkspaceId() : user.getWorkspaceId();
        Comment comment = Comment.builder()
            .projectId(project.getId())
            .workspaceId(workspaceId)
            .deliverableId(validDeliverableId)
            .authorId(user.getId())
            .message(trimmedMessage)
            .isInternal(finalIsInternal)
            .build();
        Comment saved = commentRepository.save(comment);

        Map<String, Object> ssePayload = new LinkedHashMap<>();
        ssePayload.put("commentId", saved.getId());
        ssePayload.put("deliverableId", validDeliverableId);
        ssePayload.put("isInternal", finalIsInternal);
        realtimeService.emitToProject(project.getId(), "comment", ssePayload);

        String msgPreview = trimmedMessage.length() > 80 ? trimmedMessage.substring(0, 80) : trimmedMessage;
        if (finalIsInternal) {
            notificationService.notifyStaff(
                "STATUS_CHANGED",
                "Internal Note: " + project.getName(),
                (user.getName() != null ? user.getName() : "Team member") + " posted an internal note on " + project.getProjectCode() + ".",
                project.getId(),
                workspaceId
            );
        } else if (Roles.FIRM_OWNER.equals(user.getRole())) {
            List<Assignment> assignments = assignmentRepository.findByProjectId(project.getId());
            for (Assignment assign : assignments) {
                notificationService.createNotification(
                    assign.getAssignedTo(),
                    "STATUS_CHANGED",
                    "Feedback on " + project.getName(),
                    "Firm Owner commented: \"" + msgPreview + "...\"",
                    project.getId()
                );
            }
            notificationService.notifyStaff(
                "STATUS_CHANGED",
                "Owner Feedback: " + project.getName(),
                "Firm Owner commented: \"" + msgPreview + "...\"",
                project.getId(),
                workspaceId
            );
        } else if (project.getOwnerId() != null && !user.getId().equals(project.getOwnerId())) {
            notificationService.createNotification(
                project.getOwnerId(),
                "STATUS_CHANGED",
                "Message on " + project.getName(),
                (user.getName() != null ? user.getName() : "Production Team") + " commented: \"" + msgPreview + "...\"",
                project.getId()
            );
        }

        Map<String, Object> logMeta = new LinkedHashMap<>();
        logMeta.put("isInternal", finalIsInternal);
        logMeta.put("deliverableId", validDeliverableId);
        logMeta.put("deliverableTitle", deliverableTitle);

        activityLogRepository.save(ActivityLog.builder()
            .actorId(user.getId())
            .projectId(project.getId())
            .workspaceId(workspaceId)
            .action("COMMENT_ADDED")
            .entityType("COMMENT")
            .entityId(saved.getId())
            .metadata(logMeta)
            .build());

        return populateHelper.populateComments(List.of(saved)).get(0);
    }

    @Override
    public void deleteComment(User user, String commentId) {
        String validId = ObjectIdValidator.requireValid(commentId, "Invalid comment ID format");
        Comment comment = commentRepository.findById(validId)
            .orElseThrow(() -> new ResourceNotFoundException("Comment not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, comment.getWorkspaceId(), "comment");

        boolean isAuthor = user.getId().equals(comment.getAuthorId());
        boolean isAdmin = Roles.ADMIN.equals(user.getRole());
        if (!isAuthor && !isAdmin) {
            throw new ForbiddenException("Access denied: You can only delete your own comments");
        }

        commentRepository.deleteById(validId);
    }
}
