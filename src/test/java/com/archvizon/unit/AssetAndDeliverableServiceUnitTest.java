package com.archvizon.unit;

import com.archvizon.config.AppProperties;
import com.archvizon.constant.ProjectStatuses;
import com.archvizon.constant.Roles;
import com.archvizon.dto.request.PresignUploadRequest;
import com.archvizon.entity.Asset;
import com.archvizon.entity.Deliverable;
import com.archvizon.entity.Project;
import com.archvizon.entity.User;
import com.archvizon.exception.BadRequestException;
import com.archvizon.exception.ForbiddenException;
import com.archvizon.exception.ResourceNotFoundException;
import com.archvizon.repository.*;
import com.archvizon.service.impl.AssetServiceImpl;
import com.archvizon.service.impl.DeliverableServiceImpl;
import com.archvizon.service.interfaces.ImageProcessingService;
import com.archvizon.service.interfaces.NotificationService;
import com.archvizon.service.interfaces.RealtimeService;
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

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class AssetAndDeliverableServiceUnitTest {

    @Mock private AssetRepository assetRepository;
    @Mock private DeliverableRepository deliverableRepository;
    @Mock private ProjectRepository projectRepository;
    @Mock private AssignmentRepository assignmentRepository;
    @Mock private ActivityLogRepository activityLogRepository;
    @Mock private StorageService storageService;
    @Mock private ImageProcessingService imageProcessingService;
    @Mock private NotificationService notificationService;
    @Mock private RealtimeService realtimeService;
    @Mock private WorkspaceAccessHelper workspaceAccessHelper;
    @Mock private PopulateHelper populateHelper;

    private AssetServiceImpl assetService;
    private DeliverableServiceImpl deliverableService;
    private final String projId = "65f000000000000000000040";

    @BeforeEach
    void setUp() {
        AppProperties props = new AppProperties();
        assetService = new AssetServiceImpl(
            assetRepository, projectRepository, assignmentRepository, activityLogRepository,
            storageService, workspaceAccessHelper, populateHelper, props
        );
        deliverableService = new DeliverableServiceImpl(
            deliverableRepository, assetRepository, projectRepository, assignmentRepository,
            activityLogRepository, storageService, imageProcessingService, notificationService,
            realtimeService, workspaceAccessHelper, populateHelper, props
        );
    }

    @Test
    @DisplayName("AssetServiceImpl presign returns S3 URL when configured, local otherwise")
    void testAssetPresignModes() {
        User owner = User.builder().id("owner-1").role(Roles.FIRM_OWNER).workspaceId("ws-1").build();
        Project project = Project.builder().id(projId).ownerId("owner-1").workspaceId("ws-1").build();
        when(projectRepository.findById(projId)).thenReturn(Optional.of(project));

        PresignUploadRequest req = PresignUploadRequest.builder()
            .originalName("floorplan.png")
            .mimeType("image/png")
            .size(1024L)
            .build();

        when(storageService.isS3Configured()).thenReturn(false);
        assertEquals("local", assetService.presignAssetUpload(owner, projId, req).get("mode"));

        when(storageService.isS3Configured()).thenReturn(true);
        when(storageService.buildProjectStorageKey(projId, "floorplan.png")).thenReturn("projects/" + projId + "/floorplan.png");
        when(storageService.createPresignedUploadUrl(anyString(), eq("image/png"), eq(600)))
            .thenReturn("https://s3.example.com/put-url");

        Map<String, Object> s3Res = assetService.presignAssetUpload(owner, projId, req);
        assertEquals("s3", s3Res.get("mode"));
        assertEquals("https://s3.example.com/put-url", s3Res.get("uploadUrl"));
    }

    @Test
    @DisplayName("AssetServiceImpl confirm enforces project prefix, S3 object existence, and magic-byte header")
    void testConfirmAssetValidation() throws Exception {
        User owner = User.builder().id("owner-1").role(Roles.FIRM_OWNER).workspaceId("ws-1").build();
        Project project = Project.builder().id(projId).ownerId("owner-1").workspaceId("ws-1").build();
        when(projectRepository.findById(projId)).thenReturn(Optional.of(project));

        assertThrows(BadRequestException.class, () -> assetService.confirmAssetUpload(owner, projId, Map.of(
            "storageKey", "projects/other/file.png",
            "originalName", "file.png",
            "mimeType", "image/png",
            "size", 100
        )));

        String key = "projects/" + projId + "/file.png";
        when(storageService.getFilePath(key)).thenReturn(Path.of(key));
        when(storageService.headObject(key)).thenReturn(new StorageService.HeadResult(false, null, null));

        assertThrows(ResourceNotFoundException.class, () -> assetService.confirmAssetUpload(owner, projId, Map.of(
            "storageKey", key,
            "originalName", "file.png",
            "mimeType", "image/png",
            "size", 100
        )));

        when(storageService.headObject(key)).thenReturn(new StorageService.HeadResult(true, 100L, "image/png"));
        when(storageService.readRangeBuffer(key, 0, 63)).thenReturn(new byte[]{0x4D, 0x5A, 0x00, 0x01});

        assertThrows(BadRequestException.class, () -> assetService.confirmAssetUpload(owner, projId, Map.of(
            "storageKey", key,
            "originalName", "file.png",
            "mimeType", "image/png",
            "size", 100
        )));
        verify(storageService).deleteFile(key);
    }

    @Test
    @DisplayName("DeliverableServiceImpl restricts internal drafts from Firm Owners and releases via PM")
    void testDeliverableAccessAndRelease() {
        String delivId = "65f000000000000000000055";
        User owner = User.builder().id("owner-1").role(Roles.FIRM_OWNER).workspaceId("ws-1").build();
        User pm = User.builder().id("pm-1").role(Roles.PROJECT_MANAGER).workspaceId("ws-1").build();
        Project project = Project.builder()
            .id(projId).ownerId("owner-1").workspaceId("ws-1").status(ProjectStatuses.IN_PROGRESS).build();
        Deliverable draft = Deliverable.builder()
            .id(delivId).projectId(projId).assetId("asset-1").title("Render 1").version(1)
            .reviewStatus("PENDING_INTERNAL_REVIEW").build();

        when(projectRepository.findById(projId)).thenReturn(Optional.of(project));
        when(deliverableRepository.findById(delivId)).thenReturn(Optional.of(draft));

        assertThrows(ForbiddenException.class, () -> deliverableService.getDeliverableById(owner, delivId));
        assertThrows(ForbiddenException.class, () ->
            deliverableService.updateDeliverableStatus(owner, delivId, "READY_FOR_OWNER", ""));

        Asset asset = Asset.builder().id("asset-1").visibility("INTERNAL").build();
        when(assetRepository.findById("asset-1")).thenReturn(Optional.of(asset));
        when(deliverableRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(populateHelper.populateDeliverables(anyList())).thenReturn(List.of(Map.of("reviewStatus", "READY_FOR_OWNER")));

        Map<String, Object> updated = deliverableService.updateDeliverableStatus(pm, delivId, "READY_FOR_OWNER", "Approved internally");
        assertEquals("READY_FOR_OWNER", updated.get("reviewStatus"));
        assertEquals("OWNER_VISIBLE", asset.getVisibility());
        assertEquals(ProjectStatuses.OWNER_REVIEW, project.getStatus());
        verify(notificationService).createNotification(eq("owner-1"), eq("DELIVERABLE_UPLOADED"), anyString(), anyString(), eq(projId));
    }
}
