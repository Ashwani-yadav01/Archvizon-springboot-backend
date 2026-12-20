package com.archvizon.unit;

import com.archvizon.constant.ProjectStatuses;
import com.archvizon.constant.Roles;
import com.archvizon.dto.request.AddCommentRequest;
import com.archvizon.entity.*;
import com.archvizon.exception.BadRequestException;
import com.archvizon.exception.ForbiddenException;
import com.archvizon.repository.*;
import com.archvizon.security.UserPrincipal;
import com.archvizon.service.impl.AnalyticsServiceImpl;
import com.archvizon.service.impl.CommentServiceImpl;
import com.archvizon.service.impl.OrganizationServiceImpl;
import com.archvizon.service.impl.UserServiceImpl;
import com.archvizon.service.interfaces.NotificationService;
import com.archvizon.service.interfaces.RealtimeService;
import com.archvizon.util.PopulateHelper;
import com.archvizon.util.WorkspaceAccessHelper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class OrgUserAnalyticsAndCommentServiceUnitTest {

    @Mock private OrganizationRepository organizationRepository;
    @Mock private UserRepository userRepository;
    @Mock private ProjectRepository projectRepository;
    @Mock private AssignmentRepository assignmentRepository;
    @Mock private CommentRepository commentRepository;
    @Mock private DeliverableRepository deliverableRepository;
    @Mock private RevisionRequestRepository revisionRequestRepository;
    @Mock private ServiceRequestRepository serviceRequestRepository;
    @Mock private ActivityLogRepository activityLogRepository;
    @Mock private NotificationService notificationService;
    @Mock private RealtimeService realtimeService;
    @Mock private WorkspaceAccessHelper workspaceAccessHelper;
    @Mock private PopulateHelper populateHelper;

    @Test
    @DisplayName("OrganizationServiceImpl blocks cross-workspace addMember and owner self-removal")
    void testOrganizationMemberGuards() {
        OrganizationServiceImpl orgService = new OrganizationServiceImpl(
            organizationRepository, userRepository, projectRepository, assignmentRepository,
            notificationService, new BCryptPasswordEncoder(), workspaceAccessHelper
        );

        String orgId = "65f000000000000000000010";
        String ownerId = "65f000000000000000000011";
        String targetId = "65f000000000000000000012";

        User owner = User.builder().id(ownerId).role(Roles.FIRM_OWNER).workspaceId("ws-1").organizationId(orgId).build();
        Organization org = Organization.builder().id(orgId).workspaceId("ws-1").ownerId(ownerId).memberIds(List.of(ownerId)).build();
        User foreignUser = User.builder().id(targetId).email("other@studio.com").workspaceId("ws-2").build();

        when(organizationRepository.findById(orgId)).thenReturn(Optional.of(org));
        when(userRepository.findByEmail("other@studio.com")).thenReturn(Optional.of(foreignUser));

        assertThrows(ForbiddenException.class, () -> orgService.addMember(owner, orgId, "other@studio.com"));
        assertThrows(BadRequestException.class, () -> orgService.removeMember(owner, orgId, ownerId));
    }

    @Test
    @DisplayName("UserServiceImpl blocks self role change and organization owner demotion")
    void testUserRoleGuards() {
        UserServiceImpl userService = new UserServiceImpl(
            userRepository, organizationRepository, workspaceAccessHelper, mock(MongoTemplate.class)
        );
        String adminId = "65f000000000000000000021";
        String targetId = "65f000000000000000000022";
        User admin = User.builder().id(adminId).role(Roles.ADMIN).workspaceId("ws-1").build();

        assertThrows(BadRequestException.class, () -> userService.updateUserRole(adminId, Roles.PROJECT_MANAGER, admin));

        when(userRepository.findById(targetId)).thenReturn(Optional.of(User.builder().id(targetId).workspaceId("ws-1").build()));
        when(organizationRepository.findByOwnerId(targetId)).thenReturn(Optional.of(Organization.builder().id("org-1").build()));
        assertThrows(BadRequestException.class, () -> userService.updateUserRole(targetId, Roles.VISUALIZATION_ARTIST, admin));
    }

    @Test
    @DisplayName("CommentServiceImpl forces FIRM_OWNER comments external and protects private deletion")
    void testCommentPrivacyAndDeleteAuth() {
        CommentServiceImpl commentService = new CommentServiceImpl(
            commentRepository, projectRepository, deliverableRepository, assignmentRepository,
            activityLogRepository, notificationService, realtimeService, workspaceAccessHelper, populateHelper
        );

        String projId = "65f000000000000000000030";
        String commentId = "65f000000000000000000031";
        User owner = User.builder().id("owner-1").name("Owner").role(Roles.FIRM_OWNER).workspaceId("ws-1").build();
        User artist = User.builder().id("artist-1").name("Artist").role(Roles.VISUALIZATION_ARTIST).workspaceId("ws-1").build();
        Project project = Project.builder().id(projId).ownerId("owner-1").workspaceId("ws-1").projectCode("AV-1").name("P1").build();

        when(projectRepository.findById(projId)).thenReturn(Optional.of(project));
        when(commentRepository.save(any())).thenAnswer(inv -> {
            Comment c = inv.getArgument(0);
            c.setId(commentId);
            return c;
        });
        when(populateHelper.populateComments(anyList())).thenAnswer(inv -> {
            List<Comment> list = inv.getArgument(0);
            return list.stream().map(c -> Map.<String, Object>of("isInternal", c.getIsInternal(), "message", c.getMessage())).toList();
        });

        Map<String, Object> saved = commentService.addComment(owner, projId,
            AddCommentRequest.builder().message("Looks good!").isInternal(true).build());
        assertEquals(false, saved.get("isInternal"));

        when(commentRepository.findById(commentId)).thenReturn(Optional.of(
            Comment.builder().id(commentId).authorId("owner-1").workspaceId("ws-1").build()
        ));
        assertThrows(ForbiddenException.class, () -> commentService.deleteComment(artist, commentId));
    }

    @Test
    @DisplayName("AnalyticsServiceImpl scopes overview, distribution, velocity, and deadline risks")
    void testAnalyticsScoping() {
        AnalyticsServiceImpl analyticsService = new AnalyticsServiceImpl(
            projectRepository, deliverableRepository, revisionRequestRepository,
            serviceRequestRepository, assignmentRepository, userRepository, populateHelper
        );

        UserPrincipal pm = UserPrincipal.builder()
            .id("pm-1").role(Roles.PROJECT_MANAGER).workspaceId("ws-1").build();
        UserPrincipal owner = UserPrincipal.builder()
            .id("owner-1").role(Roles.FIRM_OWNER).workspaceId("ws-1").build();

        Project p1 = Project.builder().id("p1").workspaceId("ws-1").ownerId("owner-1").status(ProjectStatuses.COMPLETED)
            .createdAt(Instant.now().minus(4, ChronoUnit.DAYS)).updatedAt(Instant.now()).build();
        Project p2 = Project.builder().id("p2").workspaceId("ws-1").ownerId("owner-1").status(ProjectStatuses.AWAITING_INFORMATION)
            .deadline(Instant.now().minus(1, ChronoUnit.DAYS)).build();

        when(projectRepository.findByWorkspaceId("ws-1")).thenReturn(List.of(p1, p2));
        when(deliverableRepository.findByProjectIdIn(List.of("p1", "p2"))).thenReturn(List.of(
            Deliverable.builder().id("d1").reviewStatus("APPROVED").version(1).build(),
            Deliverable.builder().id("d2").reviewStatus("READY_FOR_OWNER").version(1).build()
        ));
        when(revisionRequestRepository.countByProjectIdIn(List.of("p1", "p2"))).thenReturn(3L);

        Map<String, Object> overview = analyticsService.getOverviewMetrics(pm);
        assertEquals(2, overview.get("totalProjects"));
        assertEquals(1, overview.get("completedProjects"));
        assertEquals(50, overview.get("approvalRate"));
        assertEquals(3L, overview.get("totalRevisions"));

        Map<String, Integer> dist = analyticsService.getStatusDistribution(pm);
        assertEquals(1, dist.get(ProjectStatuses.COMPLETED));
        assertEquals(1, dist.get(ProjectStatuses.AWAITING_INFORMATION));

        assertEquals(List.of(), analyticsService.getArtistVelocity(owner));

        when(userRepository.findByRoleAndAccountStatusAndWorkspaceId(Roles.VISUALIZATION_ARTIST, "ACTIVE", "ws-1"))
            .thenReturn(List.of(User.builder().id("a1").name("Artist 1").email("a@viz.com").build()));
        when(assignmentRepository.countByAssignedToAndProjectIdIn("a1", List.of("p1", "p2"))).thenReturn(2L);
        List<Map<String, Object>> vel = analyticsService.getArtistVelocity(pm);
        assertEquals(1, vel.size());
        assertEquals(2L, vel.get(0).get("assignedProjects"));

        Map<String, Object> risks = analyticsService.getDeadlineRisks(pm);
        assertEquals(1, risks.get("overdueCount"));
        assertEquals(1, risks.get("blockedCount"));
    }
}
