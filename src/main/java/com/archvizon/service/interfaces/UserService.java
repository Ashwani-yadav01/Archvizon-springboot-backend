package com.archvizon.service.interfaces;

import com.archvizon.entity.User;

import java.util.Map;

public interface UserService {

    Map<String, Object> listUsers(int page, int limit, String role, String search, String organizationId, String workspaceId);

    User getUserById(String id, User actor);

    User updateUserRole(String id, String newRole, User actor);

    User updateUserStatus(String id, String newStatus, User actor);
}
