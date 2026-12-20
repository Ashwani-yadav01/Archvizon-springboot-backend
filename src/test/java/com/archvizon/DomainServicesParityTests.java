package com.archvizon;

import com.archvizon.config.AppProperties;
import com.archvizon.controller.ReviewController;
import com.archvizon.dto.request.RespondRevisionRequest;
import com.archvizon.entity.*;
import com.archvizon.exception.ForbiddenException;
import com.archvizon.exception.GlobalExceptionHandler;
import com.archvizon.repository.*;
import com.archvizon.service.impl.EmailServiceImpl;
import com.archvizon.service.impl.RevisionServiceImpl;
import com.archvizon.service.interfaces.EmailService;
import com.archvizon.service.interfaces.NotificationService;
import com.archvizon.service.interfaces.RealtimeService;
import com.archvizon.service.interfaces.ReviewService;
import com.archvizon.util.PopulateHelper;
import com.archvizon.util.RevisionHelper;
import com.archvizon.util.WorkspaceAccessHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class DomainServicesParityTests {

    @Mock private ReviewService reviewService;
    @Mock private RealtimeService realtimeService;
    @Mock private EmailOutboxRepository emailOutboxRepository;
    @Mock private RevisionRequestRepository revisionRequestRepository;
    @Mock private DeliverableRepository deliverableRepository;
    @Mock private ProjectRepository projectRepository;
    @Mock private AssignmentRepository assignmentRepository;
    @Mock private ChangeOrderRepository changeOrderRepository;
    @Mock private ActivityLogRepository activityLogRepository;
    @Mock private UserRepository userRepository;
    @Mock private NotificationService notificationService;
    @Mock private EmailService emailService;
    @Mock private WorkspaceRepository workspaceRepository;
    @Mock private AssetRepository assetRepository;

    @Test
    @DisplayName("ReviewController handles GET portal, JSON revision, and multipart revision")
    void testReviewControllerPortalAndRevisions() throws Exception {
        ReviewController controller = new ReviewController(reviewService, realtimeService);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(new GlobalExceptionHandler(new AppProperties()))
            .build();

        when(reviewService.getReviewPortalData("valid-token")).thenReturn(Map.of(
            "project", Map.of("name", "Luxury Apartment"),
            "deliverables", List.of()
        ));

        mockMvc.perform(get("/api/v1/review/valid-token"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.project.name").value("Luxury Apartment"));

        when(reviewService.submitRevisionViaToken(eq("valid-token"), eq("d1"), any(), isNull()))
            .thenReturn(Map.of("_id", "rev1", "description", "Warm up lighting"));

        mockMvc.perform(post("/api/v1/review/valid-token/deliverables/d1/revisions")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"description\":\"Warm up lighting\",\"pin\":{\"x\":12,\"y\":34}}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.revision._id").value("rev1"));

        MockMultipartFile file = new MockMultipartFile("file", "ref.png", "image/png", new byte[]{1, 2, 3});
        when(reviewService.submitRevisionViaToken(eq("valid-token"), eq("d1"), any(), any()))
            .thenReturn(Map.of("_id", "rev2", "attachmentName", "ref.png"));

        mockMvc.perform(multipart("/api/v1/review/valid-token/deliverables/d1/revisions")
                .file(file)
                .param("description", "See attached photo")
                .param("pinX", "45")
                .param("pinY", "55"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.revision.attachmentName").value("ref.png"));
    }

    @Test
    @DisplayName("EmailServiceImpl escapes XSS payloads and blocks javascript: links")
    void testEmailServiceEscapingAndSafety() {
        AppProperties props = new AppProperties();
        // Force SMTP path to verify queue-on-failure behavior with HTML-escaped content
        props.getEmail().setHost("127.0.0.1");
        props.getEmail().setPort(25259);
        props.getEmail().setUser("test");
        props.getEmail().setPass("test");

        EmailServiceImpl impl = new EmailServiceImpl(props, emailOutboxRepository, new MockEnvironment());
        when(emailOutboxRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Map<String, Object> result = impl.sendReviewLinkEmail(
            "client@example.com",
            "<script>alert(1)</script>",
            "Studio <XYZ>",
            "Tower \"A\"",
            "AV-1",
            "javascript:alert('xss')",
            "Hi <b>Client</b>"
        );

        assertEquals(true, result.get("queued"));
        ArgumentCaptor<EmailOutbox> captor = ArgumentCaptor.forClass(EmailOutbox.class);
        verify(emailOutboxRepository).save(captor.capture());
        String html = captor.getValue().getHtml();
        assertFalse(html.contains("<script>"));
        assertTrue(html.contains("&lt;script&gt;"));
        assertTrue(html.contains("href=\"#\""));
        assertFalse(html.contains("href=\"javascript:"));
    }

    @Test
    @DisplayName("WorkspaceAccessHelper blocks cross-tenant access with 403")
    void testWorkspaceIsolationGuard() {
        WorkspaceAccessHelper helper = new WorkspaceAccessHelper(
            organizationRepositoryStub(), workspaceRepository, projectRepository, userRepository, mock(MongoTemplate.class)
        );
        User ws1User = User.builder().id("u1").role("PROJECT_MANAGER").workspaceId("ws-1").build();

        assertThrows(ForbiddenException.class, () -> helper.assertWorkspaceAccess(ws1User, "ws-2", "project"));
        assertDoesNotThrow(() -> helper.assertWorkspaceAccess(ws1User, "ws-1", "project"));
    }

    @Test
    @DisplayName("RevisionServiceImpl blocks artist from executing unapproved ADDITIONAL_WORK or PENDING revision")
    void testArtistRevisionExecutionGating() {
        String revId = "65f000000000000000000011";
        String projId = "65f000000000000000000022";
        String delivId = "65f000000000000000000033";

        User artist = User.builder().id("artist-1").role("VISUALIZATION_ARTIST").workspaceId("ws-1").build();
        Project project = Project.builder().id(projId).workspaceId("ws-1").name("P1").build();
        RevisionRequest pendingRev = RevisionRequest.builder()
            .id(revId).projectId(projId).deliverableId(delivId).assessment("PENDING").build();

        when(revisionRequestRepository.findById(revId)).thenReturn(Optional.of(pendingRev));
        when(projectRepository.findById(projId)).thenReturn(Optional.of(project));
        when(deliverableRepository.findById(delivId)).thenReturn(Optional.of(Deliverable.builder().id(delivId).build()));
        when(assignmentRepository.existsByProjectIdAndAssignedTo(projId, "artist-1")).thenReturn(true);

        WorkspaceAccessHelper wsHelper = new WorkspaceAccessHelper(
            organizationRepositoryStub(), workspaceRepository, projectRepository, userRepository, mock(MongoTemplate.class)
        );
        RevisionHelper revHelper = new RevisionHelper(revisionRequestRepository, new ObjectMapper());
        PopulateHelper popHelper = mock(PopulateHelper.class);

        RevisionServiceImpl service = new RevisionServiceImpl(
            revisionRequestRepository, deliverableRepository, projectRepository, assignmentRepository,
            changeOrderRepository, activityLogRepository, userRepository, notificationService,
            emailService, realtimeService, wsHelper, revHelper, popHelper
        );

        RespondRevisionRequest req = RespondRevisionRequest.builder().responseMessage("Done").build();
        assertThrows(ForbiddenException.class, () -> service.respondToRevision(artist, revId, req));

        pendingRev.setAssessment("ADDITIONAL_WORK");
        pendingRev.setChangeOrderId("65f000000000000000000044");
        when(changeOrderRepository.findById("65f000000000000000000044"))
            .thenReturn(Optional.of(ChangeOrder.builder().id("65f000000000000000000044").status("AWAITING_APPROVAL").build()));

        assertThrows(ForbiddenException.class, () -> service.respondToRevision(artist, revId, req));
    }

    private OrganizationRepository organizationRepositoryStub() {
        return mock(OrganizationRepository.class);
    }
}
