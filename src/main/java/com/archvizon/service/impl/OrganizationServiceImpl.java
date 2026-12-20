package com.archvizon.service.impl;

import com.archvizon.constant.Roles;
import com.archvizon.dto.request.CreateOrganizationRequest;
import com.archvizon.dto.request.ProvisionMemberRequest;
import com.archvizon.dto.request.UpdateMemberRequest;
import com.archvizon.dto.request.UpdateOrganizationRequest;
import com.archvizon.entity.Organization;
import com.archvizon.entity.Project;
import com.archvizon.entity.User;
import com.archvizon.exception.BadRequestException;
import com.archvizon.exception.ConflictException;
import com.archvizon.exception.ForbiddenException;
import com.archvizon.exception.ResourceNotFoundException;
import com.archvizon.repository.AssignmentRepository;
import com.archvizon.repository.OrganizationRepository;
import com.archvizon.repository.ProjectRepository;
import com.archvizon.repository.UserRepository;
import com.archvizon.service.interfaces.NotificationService;
import com.archvizon.service.interfaces.OrganizationService;
import com.archvizon.util.ObjectIdValidator;
import com.archvizon.util.WorkspaceAccessHelper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.security.SecureRandom;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrganizationServiceImpl implements OrganizationService {

    private static final String EMAIL_REGEX = "^\\S+@\\S+\\.\\S+$";
    private static final String TEMP_PWD_CHARS = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789!@#$%";

    private final OrganizationRepository organizationRepository;
    private final UserRepository userRepository;
    private final ProjectRepository projectRepository;
    private final AssignmentRepository assignmentRepository;
    private final NotificationService notificationService;
    private final PasswordEncoder passwordEncoder;
    private final WorkspaceAccessHelper workspaceAccessHelper;

    private final SecureRandom secureRandom = new SecureRandom();

    private void assertOrgManager(User user, Organization organization, String deniedMessage) {
        String userId = user.getId() != null ? user.getId() : "";
        String orgId = organization.getId() != null ? organization.getId() : "";
        String orgOwnerId = organization.getOwnerId() != null ? organization.getOwnerId() : "";
        String userOrgId = user.getOrganizationId() != null ? user.getOrganizationId() : "";

        boolean isFirstOwner = !orgOwnerId.isEmpty() && orgOwnerId.equals(userId) && Roles.FIRM_OWNER.equals(user.getRole());
        boolean isSameOrgFirmOwner = !orgId.isEmpty() && orgId.equals(userOrgId) && Roles.FIRM_OWNER.equals(user.getRole());
        boolean isAdmin = Roles.ADMIN.equals(user.getRole());

        if (!isFirstOwner && !isSameOrgFirmOwner && !isAdmin) {
            throw new ForbiddenException(deniedMessage);
        }
    }

    @Override
    public Map<String, Object> createOrganization(User user, CreateOrganizationRequest request) {
        if ("EXTERNAL_CLIENT".equals(user.getAccountType())
            || (!Roles.FIRM_OWNER.equals(user.getRole()) && !Roles.ADMIN.equals(user.getRole()))) {
            throw new ForbiddenException("Access denied: Only a Firm Owner can create a studio organization");
        }
        if (request == null || !StringUtils.hasText(request.getName())) {
            throw new BadRequestException("Organization name is required");
        }

        String userId = user.getId();
        if (organizationRepository.findByOwnerId(userId).isPresent()) {
            throw new ConflictException("You already own an organization. You can manage your existing organization or transfer ownership.");
        }

        String contactEmail = StringUtils.hasText(request.getContactEmail())
            ? request.getContactEmail().trim().toLowerCase()
            : user.getEmail();

        Organization organization = Organization.builder()
            .name(request.getName().trim())
            .organizationType(StringUtils.hasText(request.getOrganizationType()) ? request.getOrganizationType() : "DEVELOPER")
            .contactEmail(contactEmail)
            .phone(request.getPhone() != null ? request.getPhone() : "")
            .address(request.getAddress() != null ? request.getAddress() : new Organization.Address())
            .ownerId(userId)
            .workspaceId(ObjectIdValidator.normalizeNullable(user.getWorkspaceId()))
            .memberIds(new ArrayList<>(List.of(userId)))
            .settings(request.getSettings() != null ? request.getSettings() : new Organization.Settings())
            .build();

        organization = organizationRepository.save(organization);

        user.setOrganizationId(organization.getId());
        user.setOrganization(organization.getName());
        user.setAccountType("FIRM");
        userRepository.save(user);

        return populateOrganizationDetails(organization, false);
    }

    @Override
    public Map<String, Object> getMyOrganization(User user) {
        String userId = user.getId();
        String orgId = user.getOrganizationId();

        Organization organization = null;
        if (StringUtils.hasText(orgId)) {
            organization = organizationRepository.findById(orgId).orElse(null);
        }

        if (organization == null) {
            organization = organizationRepository.findByMemberIdsContaining(userId).orElse(null);
            if (organization != null) {
                user.setOrganizationId(organization.getId());
                userRepository.save(user);
            }
        }

        if (organization == null) {
            return null;
        }

        return populateOrganizationDetails(organization, true);
    }

    @Override
    public Map<String, Object> updateOrganization(User user, String orgId, UpdateOrganizationRequest request) {
        ObjectIdValidator.requireValid(orgId, "Invalid organization ID format");

        Organization organization = organizationRepository.findById(orgId)
            .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, organization.getWorkspaceId(), "organization");
        assertOrgManager(user, organization, "Access denied: Only the organization owner can modify details");

        if (request != null) {
            if (StringUtils.hasText(request.getName())) {
                organization.setName(request.getName().trim());
            }
            if (StringUtils.hasText(request.getOrganizationType())) {
                organization.setOrganizationType(request.getOrganizationType());
            }
            if (StringUtils.hasText(request.getContactEmail())) {
                organization.setContactEmail(request.getContactEmail().trim().toLowerCase());
            }
            if (request.getPhone() != null) {
                organization.setPhone(request.getPhone());
            }
            if (request.getAddress() != null) {
                Organization.Address addr = organization.getAddress() != null ? organization.getAddress() : new Organization.Address();
                if (request.getAddress().containsKey("street") && request.getAddress().get("street") != null) {
                    addr.setStreet(request.getAddress().get("street").toString());
                }
                if (request.getAddress().containsKey("city") && request.getAddress().get("city") != null) {
                    addr.setCity(request.getAddress().get("city").toString());
                }
                if (request.getAddress().containsKey("country") && request.getAddress().get("country") != null) {
                    addr.setCountry(request.getAddress().get("country").toString());
                }
                organization.setAddress(addr);
            }
            if (request.getSettings() != null) {
                Organization.Settings sett = organization.getSettings() != null ? organization.getSettings() : new Organization.Settings();
                if (request.getSettings().get("defaultDeadlineDays") instanceof Number n) {
                    sett.setDefaultDeadlineDays(n.intValue());
                }
                if (request.getSettings().get("notifyAllMembers") instanceof Boolean b) {
                    sett.setNotifyAllMembers(b);
                }
                organization.setSettings(sett);
            }
        }

        organization = organizationRepository.save(organization);
        return populateOrganizationDetails(organization, false);
    }

    @Override
    public Map<String, Object> addMember(User user, String orgId, String email) {
        ObjectIdValidator.requireValid(orgId, "Invalid organization ID format");
        if (!StringUtils.hasText(email)) {
            throw new BadRequestException("Member email address is required");
        }

        Organization organization = organizationRepository.findById(orgId)
            .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, organization.getWorkspaceId(), "organization");
        assertOrgManager(user, organization, "Access denied: Only the organization owner can add members");

        User targetUser = userRepository.findByEmail(email.trim().toLowerCase())
            .orElseThrow(() -> new ResourceNotFoundException(
                "No user found with email \"" + email + "\". Please invite them to register an account first."
            ));

        String orgWorkspaceId = StringUtils.hasText(organization.getWorkspaceId())
            ? organization.getWorkspaceId()
            : user.getWorkspaceId();
        if (StringUtils.hasText(targetUser.getWorkspaceId()) && StringUtils.hasText(orgWorkspaceId)
            && !targetUser.getWorkspaceId().equals(orgWorkspaceId)) {
            throw new ForbiddenException("Access denied: User belongs to another studio workspace");
        }

        List<String> members = organization.getMemberIds() != null ? new ArrayList<>(organization.getMemberIds()) : new ArrayList<>();
        if (members.contains(targetUser.getId())) {
            throw new BadRequestException("User with email \"" + email + "\" is already a member of this organization.");
        }

        if (StringUtils.hasText(orgWorkspaceId) && !orgWorkspaceId.equals(targetUser.getWorkspaceId())) {
            workspaceAccessHelper.assertWorkspacePlanQuota(orgWorkspaceId, "members", 0L);
        }

        members.add(targetUser.getId());
        organization.setMemberIds(members);
        organization = organizationRepository.save(organization);

        targetUser.setOrganizationId(organization.getId());
        targetUser.setOrganization(organization.getName());
        targetUser.setAccountType("FIRM");
        if (StringUtils.hasText(orgWorkspaceId)) {
            targetUser.setWorkspaceId(orgWorkspaceId);
        }
        userRepository.save(targetUser);

        notificationService.createNotification(
            targetUser.getId(),
            "ORGANIZATION_INVITE",
            "Added to Organization: " + organization.getName(),
            "You are now a team member of " + organization.getName() + ". You have shared access to organization projects.",
            null
        );

        return populateOrganizationDetails(organization, false);
    }

    @Override
    public Map<String, Object> provisionMember(User user, String orgId, ProvisionMemberRequest request) {
        ObjectIdValidator.requireValid(orgId, "Invalid organization ID format");
        if (request == null || !StringUtils.hasText(request.getName()) || request.getName().trim().length() < 2) {
            throw new BadRequestException("Member name must be at least 2 characters");
        }

        boolean hasExplicitEmail = StringUtils.hasText(request.getEmail());
        if (hasExplicitEmail && !request.getEmail().trim().matches(EMAIL_REGEX)) {
            throw new BadRequestException("A valid email address is required");
        }

        boolean hasExplicitPassword = StringUtils.hasText(request.getPassword());
        if (hasExplicitPassword && request.getPassword().length() < 8) {
            throw new BadRequestException("Temporary password must be at least 8 characters long");
        }

        List<String> allowedRoles = List.of(Roles.VISUALIZATION_ARTIST, Roles.PROJECT_MANAGER, Roles.FIRM_OWNER);
        if (StringUtils.hasText(request.getRole()) && !allowedRoles.contains(request.getRole())) {
            throw new BadRequestException("Invalid role specified. Must be FIRM_OWNER, PROJECT_MANAGER, or VISUALIZATION_ARTIST.");
        }
        String assignedRole = StringUtils.hasText(request.getRole()) ? request.getRole() : Roles.VISUALIZATION_ARTIST;

        Organization organization = organizationRepository.findById(orgId)
            .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, organization.getWorkspaceId(), "organization");
        assertOrgManager(user, organization, "Access denied: Only the organization owner can provision team members");

        String orgWorkspaceId = StringUtils.hasText(organization.getWorkspaceId())
            ? organization.getWorkspaceId()
            : user.getWorkspaceId();

        String normalizedEmail;
        if (hasExplicitEmail) {
            normalizedEmail = request.getEmail().trim().toLowerCase();
        } else {
            String candidate = buildEmployeeEmailCandidate(request.getName(), organization.getName(), false);
            if (userRepository.findByEmail(candidate).isPresent()) {
                candidate = buildEmployeeEmailCandidate(request.getName(), organization.getName(), true);
            }
            normalizedEmail = candidate;
        }

        String resolvedPassword = hasExplicitPassword ? request.getPassword() : generateRandomPassword();
        Optional<User> existingOpt = userRepository.findByEmail(normalizedEmail);

        if (existingOpt.isPresent()) {
            User existingUser = existingOpt.get();
            if (StringUtils.hasText(existingUser.getWorkspaceId()) && StringUtils.hasText(orgWorkspaceId)
                && !existingUser.getWorkspaceId().equals(orgWorkspaceId)) {
                throw new ForbiddenException("Access denied: User belongs to another studio workspace");
            }
            if (Roles.ADMIN.equals(existingUser.getRole())) {
                throw new ForbiddenException("Cannot overwrite the role of a platform administrator");
            }
            if (organization.getOwnerId() != null && organization.getOwnerId().equals(existingUser.getId())) {
                throw new BadRequestException("Cannot overwrite the role of the organization owner");
            }
            List<String> members = organization.getMemberIds() != null ? new ArrayList<>(organization.getMemberIds()) : new ArrayList<>();
            if (members.contains(existingUser.getId())) {
                throw new BadRequestException("User with email \"" + normalizedEmail + "\" is already a member of this firm.");
            }

            existingUser.setOrganizationId(organization.getId());
            existingUser.setOrganization(organization.getName());
            existingUser.setAccountType("FIRM");
            existingUser.setRole(assignedRole);
            if (StringUtils.hasText(orgWorkspaceId)) {
                existingUser.setWorkspaceId(orgWorkspaceId);
            }
            existingUser = userRepository.save(existingUser);

            members.add(existingUser.getId());
            organization.setMemberIds(members);
            organization = organizationRepository.save(organization);

            notificationService.createNotification(
                existingUser.getId(),
                "ORGANIZATION_INVITE",
                "Added to " + organization.getName(),
                "You have been added to " + organization.getName() + " as a " + assignedRole.replace('_', ' ') + ".",
                null
            );

            Map<String, Object> memberMap = new LinkedHashMap<>();
            memberMap.put("id", existingUser.getId());
            memberMap.put("name", existingUser.getName());
            memberMap.put("email", existingUser.getEmail());
            memberMap.put("role", existingUser.getRole());

            return Map.of(
                "organization", populateOrganizationDetails(organization, false),
                "member", memberMap
            );
        }

        workspaceAccessHelper.assertWorkspacePlanQuota(orgWorkspaceId, "members", 0L);

        User newMember = User.builder()
            .name(request.getName().trim())
            .email(normalizedEmail)
            .passwordHash(passwordEncoder.encode(resolvedPassword))
            .role(assignedRole)
            .organizationId(organization.getId())
            .organization(organization.getName())
            .workspaceId(ObjectIdValidator.normalizeNullable(orgWorkspaceId))
            .accountType("FIRM")
            .accountStatus("ACTIVE")
            .build();
        newMember = userRepository.save(newMember);

        List<String> members = organization.getMemberIds() != null ? new ArrayList<>(organization.getMemberIds()) : new ArrayList<>();
        members.add(newMember.getId());
        organization.setMemberIds(members);
        organization = organizationRepository.save(organization);

        notificationService.createNotification(
            newMember.getId(),
            "ORGANIZATION_INVITE",
            "Welcome to " + organization.getName(),
            "You have been added to " + organization.getName() + " as a " + assignedRole.replace('_', ' ') + ". You can now access your studio dashboard.",
            null
        );

        Map<String, Object> memberMap = new LinkedHashMap<>();
        memberMap.put("id", newMember.getId());
        memberMap.put("name", newMember.getName());
        memberMap.put("email", newMember.getEmail());
        memberMap.put("role", newMember.getRole());
        memberMap.put("temporaryPassword", resolvedPassword);

        return Map.of(
            "organization", populateOrganizationDetails(organization, false),
            "member", memberMap
        );
    }

    @Override
    public Map<String, Object> updateMemberRole(User user, String orgId, String memberUserId, String newRole) {
        ObjectIdValidator.requireValid(orgId, "Invalid ID format");
        ObjectIdValidator.requireValid(memberUserId, "Invalid ID format");

        Organization organization = organizationRepository.findById(orgId)
            .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, organization.getWorkspaceId(), "organization");
        assertOrgManager(user, organization, "Access denied: Only the organization owner can change member roles");

        List<String> allowedRoles = List.of(Roles.VISUALIZATION_ARTIST, Roles.PROJECT_MANAGER, Roles.FIRM_OWNER);
        if (!allowedRoles.contains(newRole)) {
            throw new BadRequestException("Invalid role specified. Must be FIRM_OWNER, PROJECT_MANAGER, or VISUALIZATION_ARTIST.");
        }

        if (organization.getMemberIds() == null || !organization.getMemberIds().contains(memberUserId)) {
            throw new ResourceNotFoundException("User is not a member of this organization");
        }
        if (organization.getOwnerId() != null && organization.getOwnerId().equals(memberUserId)) {
            throw new BadRequestException("Cannot change the role of the organization owner");
        }

        userRepository.findById(memberUserId).ifPresent(u -> {
            u.setRole(newRole);
            userRepository.save(u);
        });

        return populateOrganizationDetails(organization, false);
    }

    @Override
    public Map<String, Object> updateMember(User user, String orgId, String memberUserId, UpdateMemberRequest request) {
        ObjectIdValidator.requireValid(orgId, "Invalid ID format");
        ObjectIdValidator.requireValid(memberUserId, "Invalid ID format");

        Organization organization = organizationRepository.findById(orgId)
            .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, organization.getWorkspaceId(), "organization");
        assertOrgManager(user, organization, "Access denied: Only the organization owner can modify members");

        if (organization.getMemberIds() == null || !organization.getMemberIds().contains(memberUserId)) {
            throw new ResourceNotFoundException("User is not a member of this organization");
        }

        User targetUser = userRepository.findById(memberUserId)
            .orElseThrow(() -> new ResourceNotFoundException("Member account not found"));

        if (Roles.ADMIN.equals(targetUser.getRole()) && !Roles.ADMIN.equals(user.getRole())) {
            throw new ForbiddenException("Cannot modify a platform administrator account");
        }

        boolean isTargetOrgOwner = organization.getOwnerId() != null && organization.getOwnerId().equals(memberUserId);

        if (request != null) {
            if (request.getName() != null) {
                String trimmedName = request.getName().trim();
                if (trimmedName.length() < 2) {
                    throw new BadRequestException("Member name must be at least 2 characters");
                }
                targetUser.setName(trimmedName);
            }
            if (request.getPhone() != null) {
                targetUser.setPhone(request.getPhone().trim());
            }
            if (request.getRole() != null && !request.getRole().equals(targetUser.getRole())) {
                if (isTargetOrgOwner) {
                    throw new BadRequestException("Cannot change the role of the organization owner");
                }
                List<String> allowedRoles = List.of(Roles.VISUALIZATION_ARTIST, Roles.PROJECT_MANAGER, Roles.FIRM_OWNER);
                if (!allowedRoles.contains(request.getRole())) {
                    throw new BadRequestException("Invalid role specified. Must be FIRM_OWNER, PROJECT_MANAGER, or VISUALIZATION_ARTIST.");
                }
                targetUser.setRole(request.getRole());
            }
            if (request.getAccountStatus() != null && !request.getAccountStatus().equals(targetUser.getAccountStatus())) {
                if (isTargetOrgOwner) {
                    throw new BadRequestException("Cannot suspend the organization owner");
                }
                if (!List.of("ACTIVE", "SUSPENDED").contains(request.getAccountStatus())) {
                    throw new BadRequestException("Invalid account status. Must be ACTIVE or SUSPENDED");
                }
                targetUser.setAccountStatus(request.getAccountStatus());
            }
        }

        userRepository.save(targetUser);
        return populateOrganizationDetails(organization, false);
    }

    @Override
    public Map<String, Object> removeMember(User user, String orgId, String memberUserId) {
        ObjectIdValidator.requireValid(orgId, "Invalid ID format");
        ObjectIdValidator.requireValid(memberUserId, "Invalid ID format");

        Organization organization = organizationRepository.findById(orgId)
            .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, organization.getWorkspaceId(), "organization");

        boolean isSelfLeaving = Objects.equals(user.getId(), memberUserId);
        if (!isSelfLeaving) {
            assertOrgManager(user, organization, "Access denied: You cannot remove members from this organization");
        }

        if (organization.getOwnerId() != null && organization.getOwnerId().equals(memberUserId)) {
            throw new BadRequestException("The organization owner cannot be removed. You must transfer ownership first or delete the organization.");
        }

        if (organization.getMemberIds() != null) {
            organization.getMemberIds().removeIf(id -> id.equals(memberUserId));
            organization = organizationRepository.save(organization);
        }

        User targetUser = userRepository.findById(memberUserId).orElse(null);
        if (targetUser != null) {
            targetUser.setOrganizationId(null);
            targetUser.setOrganization("");
            if (StringUtils.hasText(organization.getWorkspaceId())
                && organization.getWorkspaceId().equals(targetUser.getWorkspaceId())) {
                targetUser.setWorkspaceId(null);
            }
            if (Roles.PROJECT_MANAGER.equals(targetUser.getRole()) || Roles.VISUALIZATION_ARTIST.equals(targetUser.getRole())) {
                targetUser.setRole(Roles.FIRM_OWNER);
            }
            userRepository.save(targetUser);
        }

        Set<String> orgProjectIds = new HashSet<>();
        projectRepository.findByOrganizationId(organization.getId()).forEach(p -> orgProjectIds.add(p.getId()));
        if (StringUtils.hasText(organization.getWorkspaceId())) {
            projectRepository.findByWorkspaceId(organization.getWorkspaceId()).forEach(p -> orgProjectIds.add(p.getId()));
        }
        if (!orgProjectIds.isEmpty()) {
            assignmentRepository.deleteByAssignedToAndProjectIdIn(memberUserId, new ArrayList<>(orgProjectIds));
        }

        return populateOrganizationDetails(organization, false);
    }

    private Map<String, Object> populateOrganizationDetails(Organization organization, boolean includeProjectCount) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("_id", organization.getId());
        map.put("id", organization.getId());
        map.put("name", organization.getName());
        map.put("organizationType", organization.getOrganizationType());
        map.put("contactEmail", organization.getContactEmail());
        map.put("phone", organization.getPhone());
        map.put("address", organization.getAddress());
        map.put("workspaceId", organization.getWorkspaceId());
        map.put("settings", organization.getSettings());
        map.put("createdAt", organization.getCreatedAt());
        map.put("updatedAt", organization.getUpdatedAt());

        if (StringUtils.hasText(organization.getOwnerId())) {
            userRepository.findById(organization.getOwnerId()).ifPresentOrElse(owner -> {
                Map<String, Object> ownerMap = new LinkedHashMap<>();
                ownerMap.put("_id", owner.getId());
                ownerMap.put("id", owner.getId());
                ownerMap.put("name", owner.getName());
                ownerMap.put("email", owner.getEmail());
                ownerMap.put("role", owner.getRole());
                map.put("ownerId", ownerMap);
            }, () -> map.put("ownerId", organization.getOwnerId()));
        } else {
            map.put("ownerId", null);
        }

        List<Map<String, Object>> members = new ArrayList<>();
        if (organization.getMemberIds() != null && !organization.getMemberIds().isEmpty()) {
            Map<String, User> userCache = new HashMap<>();
            userRepository.findAllById(organization.getMemberIds()).forEach(u -> userCache.put(u.getId(), u));
            for (String mId : organization.getMemberIds()) {
                User m = userCache.get(mId);
                if (m != null) {
                    Map<String, Object> md = new LinkedHashMap<>();
                    md.put("_id", m.getId());
                    md.put("id", m.getId());
                    md.put("name", m.getName());
                    md.put("email", m.getEmail());
                    md.put("role", m.getRole());
                    md.put("accountStatus", m.getAccountStatus());
                    md.put("phone", m.getPhone());
                    md.put("organization", m.getOrganization());
                    md.put("createdAt", m.getCreatedAt());
                    members.add(md);
                }
            }
        }
        map.put("memberIds", members);

        if (includeProjectCount) {
            Set<String> countedIds = new HashSet<>();
            projectRepository.findByOrganizationId(organization.getId()).forEach(p -> countedIds.add(p.getId()));
            if (organization.getMemberIds() != null) {
                for (String mId : organization.getMemberIds()) {
                    projectRepository.findByOwnerId(mId).forEach(p -> countedIds.add(p.getId()));
                }
            }
            map.put("projectCount", countedIds.size());
        }

        return map;
    }

    private String generateRandomPassword() {
        StringBuilder sb = new StringBuilder("AV-");
        for (int i = 0; i < 10; i++) {
            sb.append(TEMP_PWD_CHARS.charAt(secureRandom.nextInt(TEMP_PWD_CHARS.length())));
        }
        return sb.toString();
    }

    private String buildEmployeeEmailCandidate(String name, String orgName, boolean withRandomSuffix) {
        String nameSlug = (name != null ? name : "employee").trim().toLowerCase()
            .replaceAll("[^a-z0-9]+", ".")
            .replaceAll("^\\.+|\\.+$", "");
        if (nameSlug.isEmpty()) nameSlug = "employee";
        String orgSlug = (orgName != null ? orgName : "studio").trim().toLowerCase()
            .replaceAll("[^a-z0-9]+", "");
        if (orgSlug.isEmpty()) orgSlug = "studio";
        String suffix = withRandomSuffix ? "." + (1000 + secureRandom.nextInt(9000)) : "";
        return nameSlug + suffix + "@" + orgSlug + ".archvizon.com";
    }
}
