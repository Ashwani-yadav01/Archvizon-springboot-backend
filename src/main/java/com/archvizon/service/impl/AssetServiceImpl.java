package com.archvizon.service.impl;

import com.archvizon.config.AppProperties;
import com.archvizon.constant.Roles;
import com.archvizon.dto.request.PresignUploadRequest;
import com.archvizon.entity.ActivityLog;
import com.archvizon.entity.Asset;
import com.archvizon.entity.Project;
import com.archvizon.entity.User;
import com.archvizon.exception.BadRequestException;
import com.archvizon.exception.ForbiddenException;
import com.archvizon.exception.ResourceNotFoundException;
import com.archvizon.repository.ActivityLogRepository;
import com.archvizon.repository.AssetRepository;
import com.archvizon.repository.AssignmentRepository;
import com.archvizon.repository.ProjectRepository;
import com.archvizon.service.interfaces.AssetService;
import com.archvizon.service.interfaces.StorageService;
import com.archvizon.util.FileValidationUtil;
import com.archvizon.util.ObjectIdValidator;
import com.archvizon.util.PopulateHelper;
import com.archvizon.util.WorkspaceAccessHelper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class AssetServiceImpl implements AssetService {

    private final AssetRepository assetRepository;
    private final ProjectRepository projectRepository;
    private final AssignmentRepository assignmentRepository;
    private final ActivityLogRepository activityLogRepository;
    private final StorageService storageService;
    private final WorkspaceAccessHelper workspaceAccessHelper;
    private final PopulateHelper populateHelper;
    private final AppProperties appProperties;

    private Project verifyProjectAccess(User user, String projectId) {
        String validProjectId = ObjectIdValidator.requireValid(projectId, "Invalid project ID format");
        Project project = projectRepository.findById(validProjectId)
            .orElseThrow(() -> new ResourceNotFoundException("Project not found"));

        workspaceAccessHelper.assertWorkspaceAccess(user, project.getWorkspaceId(), "project");

        String userId = user.getId();
        boolean isOwner = userId.equals(project.getOwnerId());
        boolean isInvitedClient = project.getInvitedClientIds() != null && project.getInvitedClientIds().contains(userId);
        boolean isSameOrg = user.getOrganizationId() != null
            && project.getOrganizationId() != null
            && user.getOrganizationId().equals(project.getOrganizationId());
        boolean isFirstOwner = workspaceAccessHelper.isFirstFirmOwner(user, project.getOrganizationId(), project.getWorkspaceId());
        boolean isStaff = Roles.ADMIN.equals(user.getRole()) || Roles.PROJECT_MANAGER.equals(user.getRole());

        if ("EXTERNAL_CLIENT".equals(user.getAccountType()) && !isInvitedClient && !isOwner) {
            throw new ForbiddenException("Access denied: You were not invited to this project");
        }

        if (Roles.VISUALIZATION_ARTIST.equals(user.getRole())) {
            boolean isAssigned = assignmentRepository.existsByProjectIdAndAssignedTo(project.getId(), userId);
            if (!isAssigned) {
                throw new ForbiddenException("Access denied: You are not assigned to this project");
            }
        } else if (!isOwner && !isSameOrg && !isFirstOwner && !isInvitedClient && !isStaff) {
            throw new ForbiddenException("Access denied: You do not have permission to access assets for this project");
        }

        return project;
    }

    @Override
    public Asset uploadAsset(
        User user,
        String projectId,
        MultipartFile file,
        String category,
        String visibility,
        String serviceRequestId
    ) throws IOException {
        Project project = verifyProjectAccess(user, projectId);
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("No file provided for upload");
        }

        FileValidationUtil.validateMultipartFile(file, appProperties.getUpload().getMaxSizeMb());

        String workspaceId = project.getWorkspaceId() != null ? project.getWorkspaceId() : user.getWorkspaceId();
        workspaceAccessHelper.assertWorkspacePlanQuota(workspaceId, "storage", file.getSize());

        String storageKey = storageService.storeProjectFile(project.getId(), file);
        try {
            Asset asset = Asset.builder()
                .projectId(project.getId())
                .workspaceId(workspaceId)
                .serviceRequestId(ObjectIdValidator.isValid(serviceRequestId) ? serviceRequestId : null)
                .uploadedBy(user.getId())
                .storageKey(storageKey)
                .originalName(file.getOriginalFilename())
                .mimeType(file.getContentType())
                .size(file.getSize())
                .category(category != null && !category.isBlank() ? category : "SOURCE_FILE")
                .visibility(visibility != null && !visibility.isBlank() ? visibility : "OWNER_VISIBLE")
                .version(1)
                .build();

            Asset saved = assetRepository.save(asset);

            activityLogRepository.save(ActivityLog.builder()
                .actorId(user.getId())
                .projectId(project.getId())
                .workspaceId(workspaceId)
                .action("ASSET_UPLOADED")
                .entityType("ASSET")
                .entityId(saved.getId())
                .metadata(Map.of(
                    "originalName", saved.getOriginalName() != null ? saved.getOriginalName() : "",
                    "category", saved.getCategory(),
                    "size", saved.getSize()
                ))
                .build());

            return saved;
        } catch (RuntimeException ex) {
            storageService.deleteFile(storageKey);
            throw ex;
        }
    }

    @Override
    public Map<String, Object> presignAssetUpload(User user, String projectId, PresignUploadRequest request) {
        Project project = verifyProjectAccess(user, projectId);
        FileValidationUtil.ValidatedMetadata validated = FileValidationUtil.validateUploadMetadata(
            request.getOriginalName(),
            request.getMimeType(),
            request.getSize(),
            appProperties.getUpload().getMaxSizeMb()
        );
        String workspaceId = project.getWorkspaceId() != null ? project.getWorkspaceId() : user.getWorkspaceId();
        workspaceAccessHelper.assertWorkspacePlanQuota(workspaceId, "storage", validated.size());

        if (!storageService.isS3Configured()) {
            return Map.of("mode", "local");
        }

        String storageKey = storageService.buildProjectStorageKey(project.getId(), request.getOriginalName());
        String uploadUrl = storageService.createPresignedUploadUrl(storageKey, validated.mimeType(), 600);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("mode", "s3");
        res.put("uploadUrl", uploadUrl);
        res.put("storageKey", storageKey);
        res.put("mimeType", validated.mimeType());
        res.put("expiresIn", 600);
        return res;
    }

    @Override
    public Asset confirmAssetUpload(User user, String projectId, Map<String, Object> body) {
        Project project = verifyProjectAccess(user, projectId);
        String storageKey = body.get("storageKey") != null ? String.valueOf(body.get("storageKey")) : null;
        String originalName = body.get("originalName") != null ? String.valueOf(body.get("originalName")) : null;
        String mimeType = body.get("mimeType") != null ? String.valueOf(body.get("mimeType")) : null;
        Long size = body.get("size") instanceof Number n ? n.longValue() : null;
        String category = body.get("category") != null ? String.valueOf(body.get("category")) : "SOURCE_FILE";
        String visibility = body.get("visibility") != null ? String.valueOf(body.get("visibility")) : "OWNER_VISIBLE";
        String serviceRequestId = body.get("serviceRequestId") != null ? String.valueOf(body.get("serviceRequestId")) : null;

        String expectedPrefix = "projects/" + project.getId() + "/";
        if (storageKey == null || !storageKey.startsWith(expectedPrefix)) {
            throw new BadRequestException("Invalid storageKey for this project");
        }
        storageService.getFilePath(storageKey);

        FileValidationUtil.ValidatedMetadata validated = FileValidationUtil.validateUploadMetadata(
            originalName,
            mimeType,
            size,
            appProperties.getUpload().getMaxSizeMb()
        );

        StorageService.HeadResult head = storageService.headObject(storageKey);
        if (!head.exists()) {
            throw new ResourceNotFoundException("Uploaded file not found in object storage");
        }

        try {
            byte[] headerBuf = storageService.readRangeBuffer(storageKey, 0, 63);
            FileValidationUtil.validateFileHeaderBuffer(headerBuf, validated.ext());
        } catch (Exception ex) {
            storageService.deleteFile(storageKey);
            if (ex instanceof RuntimeException re) {
                throw re;
            }
            throw new BadRequestException("Failed to validate uploaded file header");
        }

        long actualSize = head.contentLength() != null ? head.contentLength() : validated.size();
        String workspaceId = project.getWorkspaceId() != null ? project.getWorkspaceId() : user.getWorkspaceId();
        workspaceAccessHelper.assertWorkspacePlanQuota(workspaceId, "storage", actualSize);

        Asset asset = Asset.builder()
            .projectId(project.getId())
            .workspaceId(workspaceId)
            .serviceRequestId(ObjectIdValidator.isValid(serviceRequestId) ? serviceRequestId : null)
            .uploadedBy(user.getId())
            .storageKey(storageKey)
            .originalName(originalName)
            .mimeType(validated.mimeType())
            .size(actualSize)
            .category(category)
            .visibility(visibility)
            .version(1)
            .build();

        Asset saved = assetRepository.save(asset);

        activityLogRepository.save(ActivityLog.builder()
            .actorId(user.getId())
            .projectId(project.getId())
            .workspaceId(workspaceId)
            .action("ASSET_UPLOADED")
            .entityType("ASSET")
            .entityId(saved.getId())
            .metadata(Map.of(
                "originalName", saved.getOriginalName() != null ? saved.getOriginalName() : "",
                "category", saved.getCategory(),
                "size", saved.getSize(),
                "directUpload", true
            ))
            .build());

        return saved;
    }

    @Override
    public List<Map<String, Object>> getProjectAssets(User user, String projectId) {
        verifyProjectAccess(user, projectId);
        List<Asset> assets = assetRepository.findByProjectIdOrderByCreatedAtDesc(projectId);
        return populateHelper.populateAssets(assets);
    }

    @Override
    public AssetDownloadResult getAssetForDownload(User user, String assetId) {
        String validAssetId = ObjectIdValidator.requireValid(assetId, "Invalid asset ID format");
        Asset asset = assetRepository.findById(validAssetId)
            .orElseThrow(() -> new ResourceNotFoundException("Asset not found"));

        verifyProjectAccess(user, asset.getProjectId());

        StorageService.ResolvedDownload resolved = storageService.resolveDownloadOrStream(
            asset.getStorageKey(),
            asset.getOriginalName(),
            "attachment",
            asset.getMimeType(),
            "Asset file is missing from storage"
        );
        return new AssetDownloadResult(asset, resolved);
    }

    @Override
    public void deleteAsset(User user, String projectId, String assetId) {
        Project project = verifyProjectAccess(user, projectId);
        String validAssetId = ObjectIdValidator.requireValid(assetId, "Invalid asset ID format");

        Asset asset = assetRepository.findByIdAndProjectId(validAssetId, project.getId())
            .orElseThrow(() -> new ResourceNotFoundException("Asset not found on this project"));

        boolean isFirstOwner = workspaceAccessHelper.isFirstFirmOwner(user, project.getOrganizationId(), project.getWorkspaceId());
        if (!"DRAFT".equals(project.getStatus()) && !Roles.ADMIN.equals(user.getRole()) && !isFirstOwner) {
            throw new BadRequestException("Assets can only be deleted while the project is in DRAFT status");
        }

        storageService.deleteFile(asset.getStorageKey());
        if (asset.getThumbnailStorageKey() != null && !asset.getThumbnailStorageKey().isBlank()) {
            storageService.deleteFile(asset.getThumbnailStorageKey());
        }
        if (asset.getWatermarkedStorageKey() != null && !asset.getWatermarkedStorageKey().isBlank()) {
            storageService.deleteFile(asset.getWatermarkedStorageKey());
        }
        assetRepository.deleteById(asset.getId());

        String workspaceId = project.getWorkspaceId() != null ? project.getWorkspaceId() : user.getWorkspaceId();
        activityLogRepository.save(ActivityLog.builder()
            .actorId(user.getId())
            .projectId(project.getId())
            .workspaceId(workspaceId)
            .action("ASSET_DELETED")
            .entityType("ASSET")
            .entityId(asset.getId())
            .metadata(Map.of("originalName", asset.getOriginalName() != null ? asset.getOriginalName() : ""))
            .build());
    }
}
