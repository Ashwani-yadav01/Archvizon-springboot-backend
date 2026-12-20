package com.archvizon.service.interfaces;

import com.archvizon.dto.request.AssignMemberRequest;
import com.archvizon.entity.User;

import java.util.List;
import java.util.Map;

public interface AssignmentService {

    List<Map<String, Object>> getProjectAssignments(User user, String projectId);

    Map<String, Object> assignTeamMember(User user, String projectId, AssignMemberRequest request);

    boolean removeAssignment(User user, String projectId, String assignmentId);
}
