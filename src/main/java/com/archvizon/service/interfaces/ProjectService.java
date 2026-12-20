package com.archvizon.service.interfaces;

import com.archvizon.dto.request.CreateProjectRequest;
import com.archvizon.dto.request.RespondClarificationRequest;
import com.archvizon.dto.request.UpdateProjectRequest;
import com.archvizon.dto.request.UpdateProjectStatusRequest;
import com.archvizon.entity.Project;
import com.archvizon.entity.User;

import java.util.Map;

public interface ProjectService {

    record InvoiceResult(byte[] buffer, String filename) {}

    Map<String, Object> createProject(User user, CreateProjectRequest request);

    Map<String, Object> getProjects(User user, int page, int limit, String status, String propertyType, String search, String ownerId, String assignedTo);

    Map<String, Object> getProjectById(User user, String projectId);

    Project updateProject(User user, String projectId, UpdateProjectRequest request);

    Project lockAgreement(User user, String projectId);

    Project submitProject(User user, String projectId);

    Project updateProjectStatus(User user, String projectId, UpdateProjectStatusRequest request);

    Project respondToClarification(User user, String projectId, RespondClarificationRequest request);

    boolean deleteProject(User user, String projectId);

    Map<String, Object> duplicateProject(User user, String projectId);

    Project updateThumbnail(User user, String projectId, String thumbnailUrl);

    Map<String, Object> generateReviewLink(User user, String projectId);

    Map<String, Object> revokeReviewLink(User user, String projectId);

    Map<String, Object> sendReviewLinkEmail(User user, String projectId, String recipientEmail, String message);

    Map<String, Object> inviteExternalClient(User user, String projectId, String email, String clientName);

    InvoiceResult generateProjectInvoice(User user, String projectId);
}
