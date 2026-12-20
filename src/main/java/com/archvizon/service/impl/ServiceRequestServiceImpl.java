package com.archvizon.service.impl;

import com.archvizon.constant.Roles;
import com.archvizon.dto.request.AddServiceRequestDto;
import com.archvizon.entity.ActivityLog;
import com.archvizon.entity.Project;
import com.archvizon.entity.ServiceRequest;
import com.archvizon.entity.User;
import com.archvizon.exception.BadRequestException;
import com.archvizon.exception.ForbiddenException;
import com.archvizon.exception.ResourceNotFoundException;
import com.archvizon.repository.ActivityLogRepository;
import com.archvizon.repository.ProjectRepository;
import com.archvizon.repository.ServiceRequestRepository;
import com.archvizon.service.interfaces.ServiceRequestService;
import com.archvizon.util.ObjectIdValidator;
import com.archvizon.util.WorkspaceAccessHelper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class ServiceRequestServiceImpl implements ServiceRequestService {

    private static final List<String> VALID_SERVICE_TYPES = List.of(
        "CGI_RENDERING", "VIRTUAL_STAGING", "VIRTUAL_WALKTHROUGH"
    );

    private final ServiceRequestRepository serviceRequestRepository;
    private final ProjectRepository projectRepository;
    private final ActivityLogRepository activityLogRepository;
    private final WorkspaceAccessHelper workspaceAccessHelper;

    @Override
    public ServiceRequest addServiceRequest(User user, String projectId, AddServiceRequestDto request) {
        Project project = verifyProjectAccess(user, projectId);
        if (request == null || !StringUtils.hasText(request.getServiceType())
            || !VALID_SERVICE_TYPES.contains(request.getServiceType())) {
            throw new BadRequestException("Invalid service type");
        }

        ServiceRequest serviceRequest = ServiceRequest.builder()
            .projectId(project.getId())
            .serviceType(request.getServiceType())
            .requirements(request.getRequirements() != null ? request.getRequirements() : new ServiceRequest.Requirements())
            .stylePreferences(request.getStylePreferences() != null ? request.getStylePreferences() : new ServiceRequest.StylePreferences())
            .outputSpecifications(request.getOutputSpecifications() != null ? request.getOutputSpecifications() : new ServiceRequest.OutputSpecifications())
            .build();

        serviceRequest = serviceRequestRepository.save(serviceRequest);

        logActivity(user.getId(), project, "SERVICE_REQUEST_ADDED", serviceRequest.getId(),
            Map.of("serviceType", serviceRequest.getServiceType()));

        return serviceRequest;
    }

    @Override
    public List<ServiceRequest> getServiceRequests(User user, String projectId) {
        verifyProjectAccess(user, projectId);
        return serviceRequestRepository.findByProjectIdOrderByCreatedAtAsc(projectId);
    }

    @Override
    public ServiceRequest updateServiceRequest(User user, String projectId, String serviceId, AddServiceRequestDto request) {
        Project project = verifyProjectAccess(user, projectId);
        ObjectIdValidator.requireValid(serviceId, "Invalid service request ID format");

        ServiceRequest serviceRequest = serviceRequestRepository.findByIdAndProjectId(serviceId, project.getId())
            .orElseThrow(() -> new ResourceNotFoundException("Service request not found on this project"));

        if (request != null) {
            if (StringUtils.hasText(request.getServiceType())) {
                if (!VALID_SERVICE_TYPES.contains(request.getServiceType())) {
                    throw new BadRequestException("Invalid service type");
                }
                serviceRequest.setServiceType(request.getServiceType());
            }
            if (request.getRequirements() != null) {
                serviceRequest.setRequirements(request.getRequirements());
            }
            if (request.getStylePreferences() != null) {
                serviceRequest.setStylePreferences(request.getStylePreferences());
            }
            if (request.getOutputSpecifications() != null) {
                serviceRequest.setOutputSpecifications(request.getOutputSpecifications());
            }
        }

        serviceRequest = serviceRequestRepository.save(serviceRequest);

        logActivity(user.getId(), project, "SERVICE_REQUEST_UPDATED", serviceRequest.getId(),
            Map.of("serviceType", serviceRequest.getServiceType()));

        return serviceRequest;
    }

    @Override
    public boolean deleteServiceRequest(User user, String projectId, String serviceId) {
        Project project = verifyProjectAccess(user, projectId);
        ObjectIdValidator.requireValid(serviceId, "Invalid service request ID format");

        ServiceRequest serviceRequest = serviceRequestRepository.findByIdAndProjectId(serviceId, project.getId())
            .orElseThrow(() -> new ResourceNotFoundException("Service request not found on this project"));

        serviceRequestRepository.deleteById(serviceRequest.getId());

        logActivity(user.getId(), project, "SERVICE_REQUEST_REMOVED", serviceRequest.getId(),
            Map.of("serviceType", serviceRequest.getServiceType()));

        return true;
    }

    private Project verifyProjectAccess(User user, String projectId) {
        ObjectIdValidator.requireValid(projectId, "Invalid project ID format");
        Project project = projectRepository.findById(projectId)
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, project.getWorkspaceId(), "project");

        boolean isOwner = Objects.equals(project.getOwnerId(), user.getId());
        boolean isSameOrg = StringUtils.hasText(user.getOrganizationId())
            && Objects.equals(user.getOrganizationId(), project.getOrganizationId());
        boolean isFirstOwner = workspaceAccessHelper.isFirstFirmOwner(user, project.getOrganizationId(), project.getWorkspaceId());
        boolean isStaff = Roles.ADMIN.equals(user.getRole()) || Roles.PROJECT_MANAGER.equals(user.getRole());

        if (!isOwner && !isSameOrg && !isFirstOwner && !isStaff) {
            throw new ForbiddenException("Access denied: You do not have permission to manage this project");
        }
        return project;
    }

    private void logActivity(String actorId, Project project, String action, String entityId, Map<String, Object> metadata) {
        activityLogRepository.save(ActivityLog.builder()
            .actorId(actorId)
            .projectId(project.getId())
            .workspaceId(project.getWorkspaceId())
            .action(action)
            .entityType("PROJECT")
            .entityId(entityId)
            .metadata(metadata != null ? metadata : Collections.emptyMap())
            .build());
    }
}
