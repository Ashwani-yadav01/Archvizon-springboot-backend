package com.archvizon.unit;

import com.archvizon.config.AppProperties;
import com.archvizon.constant.ProjectStatuses;
import com.archvizon.constant.Roles;
import com.archvizon.dto.request.CreateProjectRequest;
import com.archvizon.dto.request.UpdateProjectRequest;
import com.archvizon.entity.Project;
import com.archvizon.entity.ServiceRequest;
import com.archvizon.entity.User;
import com.archvizon.exception.BadRequestException;
import com.archvizon.exception.ForbiddenException;
import com.archvizon.repository.*;
import com.archvizon.service.impl.ProjectServiceImpl;
import com.archvizon.service.interfaces.EmailService;
import com.archvizon.service.interfaces.InvoiceService;
import com.archvizon.service.interfaces.NotificationService;
import com.archvizon.service.interfaces.StorageService;
import com.archvizon.util.PopulateHelper;
import com.archvizon.util.WorkspaceAccessHelper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class ProjectServiceUnitTest {

    @Mock private ProjectRepository projectRepository;
    @Mock private ServiceRequestRepository serviceRequestRepository;
    @Mock private AssetRepository assetRepository;
    @Mock private AssignmentRepository assignmentRepository;
    @Mock private DeliverableRepository deliverableRepository;
    @Mock private RevisionRequestRepository revisionRequestRepository;
    @Mock private ChangeOrderRepository changeOrderRepository;
    @Mock private CommentRepository commentRepository;
    @Mock private ClientInviteRepository clientInviteRepository;
    @Mock private ActivityLogRepository activityLogRepository;
    @Mock private WorkspaceRepository workspaceRepository;
    @Mock private NotificationService notificationService;
    @Mock private StorageService storageService;
    @Mock private EmailService emailService;
    @Mock private InvoiceService invoiceService;
    @Mock private WorkspaceAccessHelper workspaceAccessHelper;
    @Mock private PopulateHelper populateHelper;
    @Mock private MongoTemplate mongoTemplate;

    private ProjectServiceImpl projectService;

    @BeforeEach
    void setUp() {
        projectService = new ProjectServiceImpl(
            projectRepository, serviceRequestRepository, assetRepository, assignmentRepository,
            deliverableRepository, revisionRequestRepository, changeOrderRepository, commentRepository,
            clientInviteRepository, activityLogRepository, workspaceRepository, notificationService,
            storageService, emailService, invoiceService, workspaceAccessHelper, populateHelper,
            new AppProperties(), mongoTemplate
        );
    }

    @Test
    @DisplayName("createProject enforces quota, forbids EXTERNAL_CLIENT, and creates project + services")
    void testCreateProject() {
        User extClient = User.builder().id("u-ext").role(Roles.FIRM_OWNER).accountType("EXTERNAL_CLIENT").build();
        CreateProjectRequest req = CreateProjectRequest.builder()
            .name("Skyline Residence")
            .services(List.of(CreateProjectRequest.ServiceItemDto.builder().serviceType("CGI_RENDERING").build()))
            .build();
        assertThrows(ForbiddenException.class, () -> projectService.createProject(extClient, req));

        User owner = User.builder()
            .id("65f000000000000000000010")
            .name("ABC Owner")
            .role(Roles.FIRM_OWNER)
            .accountType("FIRM")
            .workspaceId("65f000000000000000000020")
            .organizationId("65f000000000000000000030")
            .build();

        when(projectRepository.save(any())).thenAnswer(inv -> {
            Project p = inv.getArgument(0);
            p.setId("65f000000000000000000040");
            return p;
        });
        when(serviceRequestRepository.save(any())).thenAnswer(inv -> {
            ServiceRequest sr = inv.getArgument(0);
            sr.setId("sr-1");
            return sr;
        });

        Map<String, Object> result = projectService.createProject(owner, req);
        Project created = (Project) result.get("project");
        assertEquals(ProjectStatuses.DRAFT, created.getStatus());
        assertTrue(created.getProjectCode().startsWith("AV-"));
        verify(workspaceAccessHelper).assertWorkspacePlanQuota("65f000000000000000000020", "projects", 0L);
        verify(activityLogRepository).save(any());
    }

    @Test
    @DisplayName("updateProject blocks PM from editing locked agreement terms")
    void testLockedAgreementGuard() {
        String projId = "65f000000000000000000040";
        Project project = Project.builder()
            .id(projId)
            .workspaceId("ws-1")
            .ownerId("owner-1")
            .status(ProjectStatuses.IN_PROGRESS)
            .agreement(Project.Agreement.builder().budget(50000.0).lockedAt(Instant.now()).lockedByName("Owner").build())
            .build();

        when(projectRepository.findById(projId)).thenReturn(Optional.of(project));

        User pm = User.builder().id("pm-1").role(Roles.PROJECT_MANAGER).workspaceId("ws-1").build();
        UpdateProjectRequest updateReq = UpdateProjectRequest.builder()
            .agreement(Map.of("budget", 99000.0))
            .build();

        assertThrows(ForbiddenException.class, () -> projectService.updateProject(pm, projId, updateReq));
    }

    @Test
    @DisplayName("lockAgreement sets lock timestamp, logs activity, and notifies owner")
    void testLockAgreement() {
        String projId = "65f000000000000000000040";
        Project project = Project.builder()
            .id(projId)
            .workspaceId("ws-1")
            .ownerId("owner-1")
            .name("Gorakhpur Villas")
            .agreement(Project.Agreement.builder().budget(50000.0).build())
            .build();

        when(projectRepository.findById(projId)).thenReturn(Optional.of(project));
        when(projectRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        User pm = User.builder().id("pm-1").name("Priya PM").role(Roles.PROJECT_MANAGER).workspaceId("ws-1").build();
        Project locked = projectService.lockAgreement(pm, projId);

        assertNotNull(locked.getAgreement().getLockedAt());
        assertEquals("Priya PM", locked.getAgreement().getLockedByName());
        verify(notificationService).createNotification(eq("owner-1"), eq("STATUS_CHANGED"), anyString(), anyString(), eq(projId));
        verify(activityLogRepository).save(any());
    }

    @Test
    @DisplayName("submitProject requires at least one service request and transitions DRAFT -> SUBMITTED")
    void testSubmitProjectValidationAndSuccess() {
        String projId = "65f000000000000000000040";
        User owner = User.builder().id("owner-1").name("Owner").role(Roles.FIRM_OWNER).workspaceId("ws-1").build();
        Project project = Project.builder()
            .id(projId)
            .projectCode("AV-TEST1")
            .name("Plaza")
            .ownerId("owner-1")
            .workspaceId("ws-1")
            .status(ProjectStatuses.DRAFT)
            .build();

        when(projectRepository.findById(projId)).thenReturn(Optional.of(project));
        when(serviceRequestRepository.countByProjectId(projId)).thenReturn(0L);

        assertThrows(BadRequestException.class, () -> projectService.submitProject(owner, projId));

        when(serviceRequestRepository.countByProjectId(projId)).thenReturn(1L);
        when(projectRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Project submitted = projectService.submitProject(owner, projId);
        assertEquals(ProjectStatuses.SUBMITTED, submitted.getStatus());
        verify(notificationService).notifyStaff(eq("PROJECT_SUBMITTED"), anyString(), anyString(), eq(projId), eq("ws-1"));
    }

    @Test
    @DisplayName("generateReviewLink and revokeReviewLink toggle reviewToken and reviewLinkEnabled")
    void testReviewLinkLifecycle() {
        String projId = "65f000000000000000000040";
        User pm = User.builder().id("pm-1").name("PM").role(Roles.PROJECT_MANAGER).workspaceId("ws-1").build();
        Project project = Project.builder().id(projId).workspaceId("ws-1").name("Plaza").build();

        when(projectRepository.findById(projId)).thenReturn(Optional.of(project));
        when(projectRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Map<String, Object> generated = projectService.generateReviewLink(pm, projId);
        assertEquals(true, generated.get("reviewLinkEnabled"));
        assertNotNull(generated.get("reviewToken"));

        Map<String, Object> revoked = projectService.revokeReviewLink(pm, projId);
        assertEquals(false, revoked.get("reviewLinkEnabled"));
        assertFalse(Boolean.TRUE.equals(project.getReviewLinkEnabled()));
    }
}
