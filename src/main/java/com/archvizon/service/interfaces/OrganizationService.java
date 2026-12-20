package com.archvizon.service.interfaces;

import com.archvizon.dto.request.CreateOrganizationRequest;
import com.archvizon.dto.request.ProvisionMemberRequest;
import com.archvizon.dto.request.UpdateMemberRequest;
import com.archvizon.dto.request.UpdateOrganizationRequest;
import com.archvizon.entity.User;

import java.util.Map;

public interface OrganizationService {

    Map<String, Object> createOrganization(User user, CreateOrganizationRequest request);

    Map<String, Object> getMyOrganization(User user);

    Map<String, Object> updateOrganization(User user, String orgId, UpdateOrganizationRequest request);

    Map<String, Object> addMember(User user, String orgId, String email);

    Map<String, Object> provisionMember(User user, String orgId, ProvisionMemberRequest request);

    Map<String, Object> updateMemberRole(User user, String orgId, String memberUserId, String newRole);

    Map<String, Object> updateMember(User user, String orgId, String memberUserId, UpdateMemberRequest request);

    Map<String, Object> removeMember(User user, String orgId, String memberUserId);
}
