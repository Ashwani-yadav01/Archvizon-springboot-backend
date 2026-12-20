package com.archvizon.unit;

import com.archvizon.config.AppProperties;
import com.archvizon.dto.request.RespondRevisionRequest;
import com.archvizon.entity.*;
import com.archvizon.exception.ForbiddenException;
import com.archvizon.repository.*;
import com.archvizon.service.impl.EmailServiceImpl;
import com.archvizon.service.impl.RevisionServiceImpl;
import com.archvizon.service.interfaces.EmailService;
import com.archvizon.service.interfaces.NotificationService;
import com.archvizon.service.interfaces.RealtimeService;
import com.archvizon.util.PopulateHelper;
import com.archvizon.util.RevisionHelper;
import com.archvizon.util.WorkspaceAccessHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.mock.env.MockEnvironment;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class EmailAndRevisionUnitTest {

    @Mock private EmailOutboxRepository emailOutboxRepository;
    @Mock private RevisionRequestRepository revisionRequestRepository;
    @Mock private DeliverableRepository deliverableRepository;
    @Mock private ProjectRepository projectRepository;
    @Mock private AssignmentRepository assignmentRepository;
    @Mock private ChangeOrderRepository changeOrderRepository;
    @Mock private ActivityLogRepository activityLogRepository;
    @Mock private UserRepository userRepository;
    @Mock private WorkspaceRepository workspaceRepository;
    @Mock private OrganizationRepository organizationRepository;
    @Mock private NotificationService notificationService;
    @Mock private EmailService emailService;
    @Mock private RealtimeService realtimeService;

    @Test
    @DisplayName("EmailServiceImpl escapes XSS payloads and blocks javascript: links")
    void testEmailServiceEscapingAndSafety() {
        AppProperties props = new AppProperties();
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
            organizationRepository, workspaceRepository, projectRepository, userRepository, mock(MongoTemplate.class)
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
}
