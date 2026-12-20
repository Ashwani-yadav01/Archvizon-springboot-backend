package com.archvizon.service.interfaces;

import com.archvizon.dto.request.AddCommentRequest;
import com.archvizon.entity.User;

import java.util.List;
import java.util.Map;

public interface CommentService {

    List<Map<String, Object>> getProjectComments(User user, String projectId, String deliverableId);

    Map<String, Object> addComment(User user, String projectId, AddCommentRequest request);

    void deleteComment(User user, String commentId);
}
