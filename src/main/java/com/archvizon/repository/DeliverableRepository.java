package com.archvizon.repository;

import com.archvizon.entity.Deliverable;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface DeliverableRepository extends MongoRepository<Deliverable, String> {

    List<Deliverable> findByProjectId(String projectId);

    List<Deliverable> findByProjectIdIn(List<String> projectIds);

    List<Deliverable> findByProjectIdOrderByCreatedAtDesc(String projectId);

    List<Deliverable> findByProjectIdAndReviewStatusNotOrderByCreatedAtDesc(String projectId, String reviewStatus);

    List<Deliverable> findByProjectIdAndReviewStatusNotOrderByVersionDescCreatedAtDesc(String projectId, String reviewStatus);

    Optional<Deliverable> findByIdAndProjectIdAndReviewStatusNot(String id, String projectId, String reviewStatus);

    List<Deliverable> findByIdOrParentDeliverableIdOrderByVersionDesc(String id, String parentDeliverableId);

    List<Deliverable> findByIdOrParentDeliverableIdAndReviewStatusNotOrderByVersionDesc(String id, String parentDeliverableId, String reviewStatus);

    Optional<Deliverable> findTopByIdOrParentDeliverableIdOrderByVersionDesc(String id, String parentDeliverableId);

    long countByUploadedBy(String uploadedBy);

    long countByUploadedByAndProjectIdIn(String uploadedBy, List<String> projectIds);

    void deleteByProjectId(String projectId);
}
