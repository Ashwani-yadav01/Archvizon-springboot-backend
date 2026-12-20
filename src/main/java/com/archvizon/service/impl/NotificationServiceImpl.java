package com.archvizon.service.impl;

import com.archvizon.constant.Roles;
import com.archvizon.dto.response.PaginationMetadata;
import com.archvizon.entity.Notification;
import com.archvizon.entity.User;
import com.archvizon.exception.ResourceNotFoundException;
import com.archvizon.repository.NotificationRepository;
import com.archvizon.repository.UserRepository;
import com.archvizon.service.interfaces.NotificationService;
import com.archvizon.service.interfaces.RealtimeService;
import com.archvizon.util.ObjectIdValidator;
import com.archvizon.util.PopulateHelper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationServiceImpl implements NotificationService {

    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;
    private final MongoTemplate mongoTemplate;
    private final RealtimeService realtimeService;
    private final PopulateHelper populateHelper;

    @Override
    public Notification createNotification(String recipientId, String type, String title, String message, String relatedProjectId) {
        if (!StringUtils.hasText(recipientId) || !StringUtils.hasText(type) || !StringUtils.hasText(title) || !StringUtils.hasText(message)) {
            return null;
        }

        Notification notification = Notification.builder()
            .recipientId(recipientId)
            .type(type)
            .title(title)
            .message(message)
            .relatedProjectId(ObjectIdValidator.normalizeNullable(relatedProjectId))
            .build();

        notification = notificationRepository.save(notification);

        Map<String, Object> ssePayload = new LinkedHashMap<>();
        ssePayload.put("_id", notification.getId());
        ssePayload.put("type", notification.getType());
        ssePayload.put("title", notification.getTitle());
        ssePayload.put("message", notification.getMessage());
        ssePayload.put("relatedProjectId", notification.getRelatedProjectId());
        ssePayload.put("createdAt", notification.getCreatedAt() != null ? notification.getCreatedAt().toString() : Instant.now().toString());
        realtimeService.emitToUser(recipientId, "notification", ssePayload);

        return notification;
    }

    @Override
    public Map<String, Object> getUserNotifications(String userId, int page, int limit, Boolean unreadOnly) {
        int pageNum = Math.max(1, page);
        int limitNum = Math.min(50, Math.max(1, limit));
        Pageable pageable = PageRequest.of(pageNum - 1, limitNum);

        Page<Notification> notificationPage = Boolean.TRUE.equals(unreadOnly)
            ? notificationRepository.findByRecipientIdAndReadAtIsNullOrderByCreatedAtDesc(userId, pageable)
            : notificationRepository.findByRecipientIdOrderByCreatedAtDesc(userId, pageable);

        long unreadCount = notificationRepository.countByRecipientIdAndReadAtIsNull(userId);

        PaginationMetadata pagination = PaginationMetadata.builder()
            .page(pageNum)
            .limit(limitNum)
            .total(notificationPage.getTotalElements())
            .totalPages(notificationPage.getTotalPages())
            .build();

        return Map.of(
            "notifications", populateHelper.populateNotifications(notificationPage.getContent()),
            "unreadCount", unreadCount,
            "pagination", pagination
        );
    }

    @Override
    public Notification markAsRead(String userId, String notificationId) {
        ObjectIdValidator.requireValid(notificationId, "Invalid notification ID format");

        Notification notification = notificationRepository.findByIdAndRecipientId(notificationId, userId)
            .orElseThrow(() -> new ResourceNotFoundException("Notification not found"));

        if (notification.getReadAt() == null) {
            notification.setReadAt(Instant.now());
            notification = notificationRepository.save(notification);
        }

        return notification;
    }

    @Override
    public Map<String, Object> markAllAsRead(String userId) {
        Query query = new Query(Criteria.where("recipientId").is(userId).and("readAt").is(null));
        Update update = new Update().set("readAt", Instant.now());
        var result = mongoTemplate.updateMulti(query, update, Notification.class);
        return Map.of("modifiedCount", result.getModifiedCount());
    }

    @Override
    public List<Notification> notifyStaff(String type, String title, String message, String relatedProjectId, String workspaceId) {
        try {
            List<String> staffRoles = List.of(Roles.ADMIN, Roles.PROJECT_MANAGER);
            List<User> staff = StringUtils.hasText(workspaceId)
                ? userRepository.findByRoleInAndAccountStatusAndWorkspaceId(staffRoles, "ACTIVE", workspaceId)
                : userRepository.findByRoleInAndAccountStatus(staffRoles, "ACTIVE");

            if (staff == null || staff.isEmpty()) {
                return List.of();
            }

            List<Notification> result = new ArrayList<>();
            for (User s : staff) {
                Notification n = createNotification(s.getId(), type, title, message, relatedProjectId);
                if (n != null) {
                    result.add(n);
                }
            }
            return result;
        } catch (Exception ex) {
            log.warn("Failed to notify staff: {}", ex.getMessage());
            return List.of();
        }
    }
}
