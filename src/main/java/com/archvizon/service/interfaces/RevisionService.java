package com.archvizon.service.interfaces;

import com.archvizon.dto.request.AssessRevisionRequest;
import com.archvizon.dto.request.RequestRevisionRequest;
import com.archvizon.dto.request.RespondRevisionRequest;
import com.archvizon.entity.Project;
import com.archvizon.entity.User;

import java.util.List;
import java.util.Map;

public interface RevisionService {

    Map<String, Object> requestRevision(User user, String deliverableId, RequestRevisionRequest request);

    List<Map<String, Object>> getDeliverableRevisions(User user, String deliverableId);

    List<Map<String, Object>> getProjectRevisions(User user, String projectId);

    Map<String, Object> assessRevision(User user, String revisionId, AssessRevisionRequest request);

    Map<String, Object> respondToRevision(User user, String revisionId, RespondRevisionRequest request);

    Map<String, Object> approveDeliverable(User user, String deliverableId);

    Project completeProject(User user, String projectId);
}
