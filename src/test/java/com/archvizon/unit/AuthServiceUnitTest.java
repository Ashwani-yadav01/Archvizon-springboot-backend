package com.archvizon.unit;

import com.archvizon.config.AppProperties;
import com.archvizon.constant.Roles;
import com.archvizon.dto.request.AcceptClientInviteRequest;
import com.archvizon.dto.request.LoginRequest;
import com.archvizon.dto.request.RegisterFirmRequest;
import com.archvizon.entity.*;
import com.archvizon.exception.BadRequestException;
import com.archvizon.exception.ConflictException;
import com.archvizon.exception.ForbiddenException;
import com.archvizon.exception.UnauthorizedException;
import com.archvizon.repository.*;
import com.archvizon.security.JwtTokenProvider;
import com.archvizon.service.impl.AuthServiceImpl;
import com.archvizon.service.interfaces.EmailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class AuthServiceUnitTest {

    @Mock private UserRepository userRepository;
    @Mock private OrganizationRepository organizationRepository;
    @Mock private WorkspaceRepository workspaceRepository;
    @Mock private ClientInviteRepository clientInviteRepository;
    @Mock private ProjectRepository projectRepository;
    @Mock private EmailService emailService;

    private PasswordEncoder passwordEncoder;
    private JwtTokenProvider tokenProvider;
    private AuthServiceImpl authService;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        AppProperties appProperties = new AppProperties();
        tokenProvider = new JwtTokenProvider(appProperties);
        tokenProvider.init();
        authService = new AuthServiceImpl(
            userRepository, organizationRepository, workspaceRepository,
            clientInviteRepository, projectRepository, passwordEncoder,
            tokenProvider, emailService, appProperties
        );
    }

    @Test
    @DisplayName("registerFirm creates Workspace, Organization, Firm Owner, and JWT token")
    void testRegisterFirmSuccess() {
        when(userRepository.existsByEmail("owner@skyline.com")).thenReturn(false);
        when(workspaceRepository.save(any())).thenAnswer(inv -> {
            Workspace w = inv.getArgument(0);
            if (w.getId() == null) w.setId("ws-1");
            return w;
        });
        when(userRepository.save(any())).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            if (u.getId() == null) u.setId("user-1");
            return u;
        });
        when(organizationRepository.save(any())).thenAnswer(inv -> {
            Organization o = inv.getArgument(0);
            if (o.getId() == null) o.setId("org-1");
            return o;
        });

        RegisterFirmRequest req = RegisterFirmRequest.builder()
            .firmName("Skyline Studio")
            .organizationType("ARCHITECTURAL_FIRM")
            .name("Rohan Verma")
            .email("Owner@Skyline.com")
            .password("Password123!")
            .build();

        Map<String, Object> result = authService.registerFirm(req);

        assertNotNull(result.get("token"));
        User user = (User) result.get("user");
        Workspace ws = (Workspace) result.get("workspace");
        Organization org = (Organization) result.get("organization");
        assertEquals("owner@skyline.com", user.getEmail());
        assertEquals(Roles.FIRM_OWNER, user.getRole());
        assertEquals("ws-1", ws.getId());
        assertEquals("org-1", org.getId());
        verify(emailService).sendVerificationEmail(eq("owner@skyline.com"), eq("Rohan Verma"), anyString());
    }

    @Test
    @DisplayName("registerFirm rejects duplicate email with ConflictException")
    void testRegisterFirmDuplicateEmail() {
        when(userRepository.existsByEmail("dup@skyline.com")).thenReturn(true);

        RegisterFirmRequest req = RegisterFirmRequest.builder()
            .firmName("Skyline Studio")
            .organizationType("ARCHITECTURAL_FIRM")
            .name("Rohan")
            .email("dup@skyline.com")
            .password("Password123!")
            .build();

        assertThrows(ConflictException.class, () -> authService.registerFirm(req));
        verify(workspaceRepository, never()).save(any());
    }

    @Test
    @DisplayName("login validates password, accountStatus, and returns JWT")
    void testLoginScenarios() {
        String hash = passwordEncoder.encode("Password123!");
        User activeUser = User.builder()
            .id("u-1")
            .email("pm@xyz.com")
            .passwordHash(hash)
            .role(Roles.PROJECT_MANAGER)
            .accountType("FIRM")
            .accountStatus("ACTIVE")
            .workspaceId("ws-1")
            .organizationId("org-1")
            .build();

        when(userRepository.findByEmail("pm@xyz.com")).thenReturn(Optional.of(activeUser));
        when(userRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Map<String, Object> ok = authService.login(LoginRequest.builder().email("pm@xyz.com").password("Password123!").build());
        assertNotNull(ok.get("token"));
        assertTrue(tokenProvider.validateToken((String) ok.get("token")));

        assertThrows(UnauthorizedException.class, () ->
            authService.login(LoginRequest.builder().email("pm@xyz.com").password("WrongPass!").build()));

        activeUser.setAccountStatus("SUSPENDED");
        assertThrows(ForbiddenException.class, () ->
            authService.login(LoginRequest.builder().email("pm@xyz.com").password("Password123!").build()));
    }

    @Test
    @DisplayName("acceptClientInvite validates token, registers EXTERNAL_CLIENT, and attaches to project")
    void testAcceptClientInvite() throws Exception {
        String rawToken = "invite-secret-token";
        String tokenHash = sha256Hex(rawToken);
        ClientInvite invite = ClientInvite.builder()
            .id("inv-1")
            .projectId("65f000000000000000000001")
            .workspaceId("65f000000000000000000002")
            .email("client@external.com")
            .clientName("External Client")
            .tokenHash(tokenHash)
            .expiresAt(Instant.now().plus(2, ChronoUnit.DAYS))
            .build();
        Project project = Project.builder()
            .id("65f000000000000000000001")
            .workspaceId("65f000000000000000000002")
            .name("Luxury Tower")
            .build();

        when(clientInviteRepository.findByTokenHashAndAcceptedAtIsNull(tokenHash)).thenReturn(Optional.of(invite));
        when(projectRepository.findById("65f000000000000000000001")).thenReturn(Optional.of(project));
        when(userRepository.findByEmail("client@external.com")).thenReturn(Optional.empty());
        when(userRepository.save(any())).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId("ext-user-1");
            return u;
        });

        Map<String, Object> result = authService.acceptClientInvite(AcceptClientInviteRequest.builder()
            .token(rawToken)
            .name("Ravi Patel")
            .password("Password123!")
            .build());

        assertNotNull(result.get("token"));
        User created = (User) result.get("user");
        assertEquals("EXTERNAL_CLIENT", created.getAccountType());
        assertTrue(project.getInvitedClientIds().contains("ext-user-1"));
        assertNotNull(invite.getAcceptedAt());

        assertThrows(BadRequestException.class, () ->
            authService.acceptClientInvite(AcceptClientInviteRequest.builder().token(rawToken).password("short").build()));
    }

    private String sha256Hex(String input) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
