package com.archvizon.controller;

import com.archvizon.dto.request.PresignUploadRequest;
import com.archvizon.dto.response.ApiResponse;
import com.archvizon.entity.Asset;
import com.archvizon.entity.User;
import com.archvizon.exception.ResourceNotFoundException;
import com.archvizon.repository.UserRepository;
import com.archvizon.security.UserPrincipal;
import com.archvizon.service.interfaces.AssetService;
import com.archvizon.util.StreamResponseHelper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class AssetController {

    private final AssetService assetService;
    private final UserRepository userRepository;

    private User getUser(UserPrincipal principal) {
        return userRepository.findById(principal.getId())
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    @PostMapping(value = "/projects/{projectId}/assets", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<Asset>> uploadAsset(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String projectId,
        @RequestParam("file") MultipartFile file,
        @RequestParam(value = "category", required = false) String category,
        @RequestParam(value = "visibility", required = false) String visibility,
        @RequestParam(value = "serviceRequestId", required = false) String serviceRequestId
    ) throws IOException {
        Asset asset = assetService.uploadAsset(getUser(principal), projectId, file, category, visibility, serviceRequestId);
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success("Asset uploaded successfully", asset));
    }

    @PostMapping("/projects/{projectId}/assets/presign")
    public ResponseEntity<ApiResponse<Map<String, Object>>> presignAssetUpload(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String projectId,
        @RequestBody(required = false) PresignUploadRequest request
    ) {
        PresignUploadRequest req = request != null ? request : new PresignUploadRequest();
        Map<String, Object> result = assetService.presignAssetUpload(getUser(principal), projectId, req);
        return ResponseEntity.ok(ApiResponse.success("Asset upload URL generated", result));
    }

    @PostMapping("/projects/{projectId}/assets/confirm")
    public ResponseEntity<ApiResponse<Asset>> confirmAssetUpload(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String projectId,
        @RequestBody Map<String, Object> body
    ) {
        Asset asset = assetService.confirmAssetUpload(getUser(principal), projectId, body != null ? body : Map.of());
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success("Asset uploaded successfully", asset));
    }

    @GetMapping("/projects/{projectId}/assets")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getProjectAssets(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String projectId
    ) {
        List<Map<String, Object>> assets = assetService.getProjectAssets(getUser(principal), projectId);
        return ResponseEntity.ok(ApiResponse.success("Project assets retrieved successfully", assets));
    }

    @GetMapping("/assets/{id}/download")
    public ResponseEntity<?> downloadAsset(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String id,
        @RequestParam(value = "format", required = false) String format
    ) {
        AssetService.AssetDownloadResult result = assetService.getAssetForDownload(getUser(principal), id);
        return StreamResponseHelper.buildDownloadOrStreamResponse(
            result.resolved(),
            result.asset().getMimeType(),
            "attachment",
            result.asset().getOriginalName(),
            result.asset().getSize(),
            null,
            format
        );
    }

    @DeleteMapping("/projects/{projectId}/assets/{assetId}")
    public ResponseEntity<ApiResponse<Void>> deleteAsset(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable String projectId,
        @PathVariable String assetId
    ) {
        assetService.deleteAsset(getUser(principal), projectId, assetId);
        return ResponseEntity.ok(ApiResponse.success("Asset deleted successfully", null));
    }
}
