package com.archvizon.repository;

import com.archvizon.entity.RevisionRequest;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface RevisionRequestRepository extends MongoRepository<RevisionRequest, String> {

    List<RevisionRequest> findByDeliverableIdOrderByCreatedAtDesc(String deliverableId);

    List<RevisionRequest> findByProjectIdOrderByCreatedAtDesc(String projectId);

    List<RevisionRequest> findByProjectId(String projectId);

    long countByProjectId(String projectId);

    long countByProjectIdIn(List<String> projectIds);

    long countByDeliverableIdAndPinXNotNull(String deliverableId);

    long countByResponseRespondedBy(String respondedBy);

    long countByResponseRespondedByAndProjectIdIn(String respondedBy, List<String> projectIds);

    void deleteByProjectId(String projectId);
}
