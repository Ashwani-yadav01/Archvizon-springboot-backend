package com.archvizon.service.impl;

import com.archvizon.config.AppProperties;
import com.archvizon.constant.Roles;
import com.archvizon.dto.request.*;
import com.archvizon.entity.*;
import com.archvizon.exception.*;
import com.archvizon.repository.*;
import com.archvizon.security.JwtTokenProvider;
import com.archvizon.service.interfaces.AuthService;
import com.archvizon.service.interfaces.EmailService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private final UserRepository userRepository;
    private final OrganizationRepository organizationRepository;
    private final WorkspaceRepository workspaceRepository;
    private final ClientInviteRepository clientInviteRepository;
    private final ProjectRepository projectRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider tokenProvider;
    private final EmailService emailService;
    private final AppProperties appProperties;

    private final SecureRandom secureRandom = new SecureRandom();

    @Override
    public Map<String, Object> registerFirm(RegisterFirmRequest request) {
        String normalizedEmail = request.getEmail().trim().toLowerCase();
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new ConflictException("An account with this email address already exists");
        }

        String assignedRole = Roles.PROJECT_MANAGER.equals(request.getAccountRole())
            ? Roles.PROJECT_MANAGER
            : Roles.FIRM_OWNER;

        String passwordHash = passwordEncoder.encode(request.getPassword());
        String trimmedFirmName = request.getFirmName().trim();
        String baseSlug = trimmedFirmName.toLowerCase()
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("^-|-$", "");
        if (baseSlug.isEmpty()) baseSlug = "studio";
        String slug = baseSlug + "-" + Long.toString(System.currentTimeMillis(), 36);

        Workspace workspace = Workspace.builder()
            .name(trimmedFirmName)
            .slug(slug)
            .branding(Workspace.Branding.builder()
                .brandName(trimmedFirmName)
                .logoUrl("")
                .primaryColor("#0284c7")
                .build())
            .plan("FREE")
            .status("ACTIVE")
            .build();
        workspace = workspaceRepository.save(workspace);

        String rawVerifyToken = randomHex(24);
        String hashedVerifyToken = sha256Hex(rawVerifyToken);

        User user = User.builder()
            .name(request.getName().trim())
            .email(normalizedEmail)
            .passwordHash(passwordHash)
            .organization(trimmedFirmName)
            .phone(request.getPhone() != null ? request.getPhone().trim() : "")
            .role(assignedRole)
            .accountType("FIRM")
            .workspaceId(workspace.getId())
            .accountStatus("ACTIVE")
            .isEmailVerified(false)
            .emailVerificationToken(hashedVerifyToken)
            .emailVerificationExpires(Instant.now().plus(24, ChronoUnit.HOURS))
            .build();
        user = userRepository.save(user);

        try {
            emailService.sendVerificationEmail(user.getEmail(), user.getName(), rawVerifyToken);
        } catch (Exception ignored) {
        }

        workspace.setOwnerId(user.getId());
        workspace = workspaceRepository.save(workspace);

        Organization organization = Organization.builder()
            .name(trimmedFirmName)
            .organizationType(StringUtils.hasText(request.getOrganizationType())
                ? request.getOrganizationType()
                : "ARCHITECTURAL_FIRM")
            .contactEmail(normalizedEmail)
            .phone(request.getPhone() != null ? request.getPhone().trim() : "")
            .address(Organization.Address.builder()
                .city(request.getCity() != null ? request.getCity().trim() : "")
                .country(request.getCountry() != null ? request.getCountry().trim() : "")
                .build())
            .ownerId(user.getId())
            .workspaceId(workspace.getId())
            .memberIds(new ArrayList<>(List.of(user.getId())))
            .settings(Organization.Settings.builder()
                .defaultDeadlineDays(14)
                .notifyAllMembers(true)
                .build())
            .build();
        organization = organizationRepository.save(organization);

        user.setOrganizationId(organization.getId());
        user = userRepository.save(user);

        String token = tokenProvider.generateToken(
            user.getId(),
            user.getEmail(),
            user.getRole(),
            "FIRM",
            organization.getId(),
            workspace.getId()
        );

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("user", user);
        result.put("organization", organization);
        result.put("workspace", workspace);
        result.put("token", token);
        return result;
    }

    @Override
    public Map<String, Object> login(LoginRequest request) {
        String normalizedEmail = request.getEmail() != null ? request.getEmail().trim().toLowerCase() : "";
        User user = StringUtils.hasText(normalizedEmail)
            ? userRepository.findByEmail(normalizedEmail).orElse(null)
            : null;
        if (user == null) {
            throw new UnauthorizedException("Invalid email or password credentials");
        }

        if (!"ACTIVE".equalsIgnoreCase(user.getAccountStatus())) {
            throw new ForbiddenException("Account is currently " + user.getAccountStatus().toLowerCase());
        }

        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            throw new UnauthorizedException("Invalid email or password credentials");
        }

        user.setLastLoginAt(Instant.now());
        if (!StringUtils.hasText(user.getAccountType())) {
            user.setAccountType("FIRM");
        }
        user = userRepository.save(user);

        String token = tokenProvider.generateToken(
            user.getId(),
            user.getEmail(),
            user.getRole(),
            user.getAccountType(),
            user.getOrganizationId(),
            user.getWorkspaceId()
        );

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("user", user);
        result.put("token", token);
        return result;
    }

    @Override
    public Map<String, Object> getProfile(String userId) {
        User user = userRepository.findById(userId)
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        Map<String, Object> userMap = new LinkedHashMap<>();
        userMap.put("_id", user.getId());
        userMap.put("id", user.getId());
        userMap.put("name", user.getName());
        userMap.put("email", user.getEmail());
        userMap.put("role", user.getRole());
        userMap.put("accountType", user.getAccountType());
        userMap.put("isEmailVerified", user.getIsEmailVerified());
        userMap.put("organization", user.getOrganization());
        userMap.put("organizationId", user.getOrganizationId());
        userMap.put("workspaceId", user.getWorkspaceId());
        userMap.put("phone", user.getPhone());
        userMap.put("accountStatus", user.getAccountStatus());
        userMap.put("lastLoginAt", user.getLastLoginAt());
        userMap.put("createdAt", user.getCreatedAt());
        userMap.put("updatedAt", user.getUpdatedAt());

        if (StringUtils.hasText(user.getWorkspaceId())) {
            workspaceRepository.findById(user.getWorkspaceId()).ifPresent(ws -> userMap.put("workspace", ws));
        }

        return userMap;
    }

    @Override
    public Map<String, Object> forgotPassword(String email) {
        String normalizedEmail = email != null ? email.trim().toLowerCase() : "";
        User user = StringUtils.hasText(normalizedEmail)
            ? userRepository.findByEmail(normalizedEmail).orElse(null)
            : null;
        if (user == null) {
            return Map.of("message", "If an account exists with this email, a reset token has been generated.");
        }

        String resetToken = randomHex(32);
        user.setResetPasswordToken(sha256Hex(resetToken));
        user.setResetPasswordExpires(Instant.now().plus(1, ChronoUnit.HOURS));
        userRepository.save(user);

        String resetUrl = appProperties.getPrimaryClientUrl() + "/reset-password?token="
            + URLEncoder.encode(resetToken, StandardCharsets.UTF_8);

        if (appProperties.isProduction() || emailService.isConfigured()) {
            emailService.sendPasswordResetEmail(user.getEmail(), user.getName(), resetUrl, resetToken);
        }

        if (appProperties.isProduction()) {
            return Map.of("message", "If an account exists with this email, password reset instructions have been sent.");
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("message", "If an account exists with this email, password reset instructions have been generated.");
        res.put("resetToken", resetToken);
        return res;
    }

    @Override
    public Map<String, Object> resetPassword(ResetPasswordRequest request) {
        if (request == null || !StringUtils.hasText(request.getToken()) || !StringUtils.hasText(request.getNewPassword())) {
            throw new BadRequestException("Reset token and new password are required");
        }
        if (request.getNewPassword().length() < 8) {
            throw new BadRequestException("Password must be at least 8 characters long");
        }

        String hashedToken = sha256Hex(request.getToken());
        User user = userRepository.findByResetPasswordToken(hashedToken)
            .orElseThrow(() -> new BadRequestException("Password reset token is invalid or has expired"));

        if (user.getResetPasswordExpires() == null || !user.getResetPasswordExpires().isAfter(Instant.now())) {
            throw new BadRequestException("Password reset token is invalid or has expired");
        }

        user.setPasswordHash(passwordEncoder.encode(request.getNewPassword()));
        user.setResetPasswordToken(null);
        user.setResetPasswordExpires(null);
        userRepository.save(user);

        return Map.of("message", "Password has been successfully reset. You may now sign in.");
    }

    @Override
    public Map<String, Object> updateProfile(String userId, UpdateProfileRequest request) {
        User user = userRepository.findById(userId)
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        if (request.getName() != null) {
            user.setName(request.getName().trim());
        }
        if (request.getOrganization() != null) {
            user.setOrganization(request.getOrganization().trim());
        }
        if (request.getPhone() != null) {
            user.setPhone(request.getPhone().trim());
        }

        user = userRepository.save(user);
        return Map.of("user", user);
    }

    @Override
    public Map<String, Object> verifyEmail(String token) {
        if (!StringUtils.hasText(token)) {
            throw new BadRequestException("Verification token is required");
        }

        String hashedToken = sha256Hex(token.trim());
        User user = userRepository.findByEmailVerificationToken(hashedToken)
            .orElseThrow(() -> new BadRequestException("Verification token is invalid or has expired"));

        if (user.getEmailVerificationExpires() == null || !user.getEmailVerificationExpires().isAfter(Instant.now())) {
            throw new BadRequestException("Verification token is invalid or has expired");
        }

        user.setIsEmailVerified(true);
        user.setEmailVerificationToken(null);
        user.setEmailVerificationExpires(null);
        user = userRepository.save(user);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("user", user);
        result.put("message", "Email verified successfully");
        return result;
    }

    @Override
    public Map<String, Object> resendVerificationEmail(String userId) {
        User user = userRepository.findById(userId)
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        if (Boolean.TRUE.equals(user.getIsEmailVerified())) {
            Map<String, Object> already = new LinkedHashMap<>();
            already.put("alreadyVerified", true);
            already.put("message", "Email address is already verified");
            return already;
        }

        String rawVerifyToken = randomHex(24);
        user.setEmailVerificationToken(sha256Hex(rawVerifyToken));
        user.setEmailVerificationExpires(Instant.now().plus(24, ChronoUnit.HOURS));
        userRepository.save(user);

        emailService.sendVerificationEmail(user.getEmail(), user.getName(), rawVerifyToken);
        return Map.of("message", "Verification email sent");
    }

    @Override
    public Map<String, Object> acceptClientInvite(AcceptClientInviteRequest request) {
        if (request == null || !StringUtils.hasText(request.getToken())) {
            throw new BadRequestException("Invitation token is required");
        }
        if (!StringUtils.hasText(request.getPassword()) || request.getPassword().length() < 8) {
            throw new BadRequestException("Password must be at least 8 characters long");
        }

        String tokenHash = sha256Hex(request.getToken().trim());
        ClientInvite invite = clientInviteRepository.findByTokenHashAndAcceptedAtIsNull(tokenHash)
            .orElseThrow(() -> new BadRequestException("Client invitation link is invalid or has expired"));

        if (invite.getExpiresAt() == null || !invite.getExpiresAt().isAfter(Instant.now())) {
            throw new BadRequestException("Client invitation link is invalid or has expired");
        }

        Project project = projectRepository.findById(invite.getProjectId())
            .orElseThrow(() -> new ResourceNotFoundException("Invited project no longer exists"));

        String passwordHash = passwordEncoder.encode(request.getPassword());
        User user = userRepository.findByEmail(invite.getEmail()).orElse(null);

        if (user != null) {
            if (StringUtils.hasText(user.getWorkspaceId()) && StringUtils.hasText(invite.getWorkspaceId())
                && !user.getWorkspaceId().equals(invite.getWorkspaceId())) {
                throw new ConflictException("This email is already registered under another workspace");
            }
            if (StringUtils.hasText(request.getName())) {
                user.setName(request.getName().trim());
            }
            user.setIsEmailVerified(true);
            user = userRepository.save(user);
        } else {
            String resolvedName = StringUtils.hasText(request.getName())
                ? request.getName().trim()
                : (StringUtils.hasText(invite.getClientName()) ? invite.getClientName() : "Client Reviewer");
            String wsId = StringUtils.hasText(invite.getWorkspaceId()) ? invite.getWorkspaceId() : project.getWorkspaceId();
            user = User.builder()
                .name(resolvedName)
                .email(invite.getEmail())
                .passwordHash(passwordHash)
                .role(Roles.FIRM_OWNER)
                .accountType("EXTERNAL_CLIENT")
                .workspaceId(wsId)
                .organizationId(null)
                .accountStatus("ACTIVE")
                .isEmailVerified(true)
                .build();
            user = userRepository.save(user);
        }

        List<String> invitedIds = project.getInvitedClientIds() != null
            ? new ArrayList<>(project.getInvitedClientIds())
            : new ArrayList<>();
        if (!invitedIds.contains(user.getId())) {
            invitedIds.add(user.getId());
            project.setInvitedClientIds(invitedIds);
            projectRepository.save(project);
        }

        invite.setAcceptedAt(Instant.now());
        clientInviteRepository.save(invite);

        String jwtToken = tokenProvider.generateToken(
            user.getId(),
            user.getEmail(),
            user.getRole(),
            user.getAccountType(),
            user.getOrganizationId(),
            user.getWorkspaceId()
        );

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("user", user);
        result.put("projectId", project.getId());
        result.put("token", jwtToken);
        return result;
    }

    private String randomHex(int numBytes) {
        byte[] bytes = new byte[numBytes];
        secureRandom.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }
    }
}
