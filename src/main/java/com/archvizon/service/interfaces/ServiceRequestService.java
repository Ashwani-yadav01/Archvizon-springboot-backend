package com.archvizon.service.interfaces;

import com.archvizon.dto.request.AddServiceRequestDto;
import com.archvizon.entity.ServiceRequest;
import com.archvizon.entity.User;

import java.util.List;

public interface ServiceRequestService {

    ServiceRequest addServiceRequest(User user, String projectId, AddServiceRequestDto request);

    List<ServiceRequest> getServiceRequests(User user, String projectId);

    ServiceRequest updateServiceRequest(User user, String projectId, String serviceId, AddServiceRequestDto request);

    boolean deleteServiceRequest(User user, String projectId, String serviceId);
}
