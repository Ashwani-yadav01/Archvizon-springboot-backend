package com.archvizon.service.interfaces;

import com.archvizon.entity.Notification;

import java.util.List;
import java.util.Map;

public interface NotificationService {

    Notification createNotification(String recipientId, String type, String title, String message, String relatedProjectId);

    Map<String, Object> getUserNotifications(String userId, int page, int limit, Boolean unreadOnly);

    Notification markAsRead(String userId, String notificationId);

    Map<String, Object> markAllAsRead(String userId);

    List<Notification> notifyStaff(String type, String title, String message, String relatedProjectId, String workspaceId);

    default List<Notification> notifyStaff(String type, String title, String message, String relatedProjectId) {
        return notifyStaff(type, title, message, relatedProjectId, null);
    }
}
