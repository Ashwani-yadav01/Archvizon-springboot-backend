package com.archvizon.service.interfaces;

import com.archvizon.dto.request.PresignUploadRequest;
import com.archvizon.entity.Asset;
import com.archvizon.entity.User;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;

public interface AssetService {

    record AssetDownloadResult(Asset asset, StorageService.ResolvedDownload resolved) {}

    Asset uploadAsset(User user, String projectId, MultipartFile file, String category, String visibility, String serviceRequestId) throws IOException;

    Map<String, Object> presignAssetUpload(User user, String projectId, PresignUploadRequest request);

    Asset confirmAssetUpload(User user, String projectId, Map<String, Object> body);

    List<Map<String, Object>> getProjectAssets(User user, String projectId);

    AssetDownloadResult getAssetForDownload(User user, String assetId);

    void deleteAsset(User user, String projectId, String assetId);
}
