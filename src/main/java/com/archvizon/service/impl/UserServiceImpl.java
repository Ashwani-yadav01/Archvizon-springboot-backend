package com.archvizon.service.impl;

import com.archvizon.constant.Roles;
import com.archvizon.dto.response.PaginationMetadata;
import com.archvizon.entity.User;
import com.archvizon.exception.BadRequestException;
import com.archvizon.exception.ResourceNotFoundException;
import com.archvizon.repository.OrganizationRepository;
import com.archvizon.repository.UserRepository;
import com.archvizon.service.interfaces.UserService;
import com.archvizon.util.ObjectIdValidator;
import com.archvizon.util.WorkspaceAccessHelper;
import lombok.RequiredArgsConstructor;
import org.bson.types.ObjectId;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

    private final UserRepository userRepository;
    private final OrganizationRepository organizationRepository;
    private final WorkspaceAccessHelper workspaceAccessHelper;
    private final MongoTemplate mongoTemplate;

    @Override
    public Map<String, Object> listUsers(int page, int limit, String role, String search, String organizationId, String workspaceId) {
        int pageNum = Math.max(1, page);
        int limitNum = Math.min(50, Math.max(1, limit));
        Pageable pageable = PageRequest.of(pageNum - 1, limitNum, Sort.by(Sort.Direction.DESC, "createdAt"));

        Query query = new Query();
        List<Criteria> criteriaList = new ArrayList<>();

        if (StringUtils.hasText(role)) {
            criteriaList.add(Criteria.where("role").is(role.trim()));
        }
        if (StringUtils.hasText(workspaceId)) {
            Object wsVal = ObjectId.isValid(workspaceId) ? new ObjectId(workspaceId) : workspaceId;
            criteriaList.add(Criteria.where("workspaceId").is(wsVal));
        }
        if (StringUtils.hasText(organizationId)) {
            Object orgVal = ObjectId.isValid(organizationId) ? new ObjectId(organizationId) : organizationId;
            criteriaList.add(Criteria.where("organizationId").is(orgVal));
        }
        if (StringUtils.hasText(search)) {
            String escaped = Pattern.quote(search.trim());
            criteriaList.add(new Criteria().orOperator(
                Criteria.where("name").regex(escaped, "i"),
                Criteria.where("email").regex(escaped, "i"),
                Criteria.where("organization").regex(escaped, "i")
            ));
        }

        if (!criteriaList.isEmpty()) {
            query.addCriteria(new Criteria().andOperator(criteriaList.toArray(new Criteria[0])));
        }

        long total = mongoTemplate.count(query, User.class);
        query.with(pageable);
        List<User> users = mongoTemplate.find(query, User.class);

        PaginationMetadata pagination = PaginationMetadata.builder()
            .page(pageNum)
            .limit(limitNum)
            .total(total)
            .totalPages((int) Math.ceil((double) total / limitNum))
            .build();

        return Map.of(
            "users", users,
            "pagination", pagination
        );
    }

    @Override
    public User getUserById(String id, User actor) {
        ObjectIdValidator.requireValid(id, "Invalid user ID format");
        User user = userRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        if (actor != null) {
            workspaceAccessHelper.assertWorkspaceAccess(actor, user.getWorkspaceId(), "user");
        }
        return user;
    }

    @Override
    public User updateUserRole(String id, String newRole, User actor) {
        ObjectIdValidator.requireValid(id, "Invalid user ID format");
        if (!Roles.ALL_ROLES.contains(newRole)) {
            throw new BadRequestException("Invalid user role specified");
        }

        if (actor != null && actor.getId() != null && actor.getId().equals(id)) {
            throw new BadRequestException("You cannot change your own account role");
        }

        User target = userRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        if (actor != null) {
            workspaceAccessHelper.assertWorkspaceAccess(actor, target.getWorkspaceId(), "user");
        }

        if (organizationRepository.findByOwnerId(id).isPresent()) {
            throw new BadRequestException("Cannot change the role of an organization owner. Transfer ownership first.");
        }

        target.setRole(newRole);
        return userRepository.save(target);
    }

    @Override
    public User updateUserStatus(String id, String newStatus, User actor) {
        ObjectIdValidator.requireValid(id, "Invalid user ID format");
        List<String> validStatuses = List.of("ACTIVE", "SUSPENDED", "PENDING");
        if (newStatus == null || !validStatuses.contains(newStatus)) {
            throw new BadRequestException("Invalid account status. Must be ACTIVE, SUSPENDED, or PENDING");
        }

        User target = userRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        if (actor != null) {
            workspaceAccessHelper.assertWorkspaceAccess(actor, target.getWorkspaceId(), "user");
        }

        target.setAccountStatus(newStatus);
        return userRepository.save(target);
    }
}
