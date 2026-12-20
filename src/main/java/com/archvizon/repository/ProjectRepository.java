package com.archvizon.repository;

import com.archvizon.entity.Project;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ProjectRepository extends MongoRepository<Project, String> {

    Optional<Project> findByProjectCode(String projectCode);

    Optional<Project> findByReviewTokenAndReviewLinkEnabledTrue(String reviewToken);

    Optional<Project> findByNameAndWorkspaceId(String name, String workspaceId);

    List<Project> findByOwnerId(String ownerId);

    List<Project> findByOrganizationId(String organizationId);

    List<Project> findByWorkspaceId(String workspaceId);

    long countByOwnerId(String ownerId);

    long countByOrganizationId(String organizationId);

    long countByWorkspaceId(String workspaceId);
}
