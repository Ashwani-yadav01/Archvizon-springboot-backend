package com.archvizon.repository;

import com.archvizon.entity.Workspace;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface WorkspaceRepository extends MongoRepository<Workspace, String> {

    Optional<Workspace> findBySlug(String slug);

    boolean existsByIdAndOwnerId(String id, String ownerId);
}
