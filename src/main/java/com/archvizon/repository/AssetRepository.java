package com.archvizon.repository;

import com.archvizon.entity.Asset;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AssetRepository extends MongoRepository<Asset, String> {

    List<Asset> findByProjectIdOrderByCreatedAtDesc(String projectId);

    Optional<Asset> findByIdAndProjectId(String id, String projectId);

    void deleteByProjectId(String projectId);

    List<Asset> findByProjectId(String projectId);
}
