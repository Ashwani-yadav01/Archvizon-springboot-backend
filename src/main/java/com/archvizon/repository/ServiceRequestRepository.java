package com.archvizon.repository;

import com.archvizon.entity.ServiceRequest;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ServiceRequestRepository extends MongoRepository<ServiceRequest, String> {

    List<ServiceRequest> findByProjectId(String projectId);

    List<ServiceRequest> findByProjectIdOrderByCreatedAtAsc(String projectId);

    List<ServiceRequest> findByProjectIdIn(List<String> projectIds);

    Optional<ServiceRequest> findByIdAndProjectId(String id, String projectId);

    long countByProjectId(String projectId);

    void deleteByProjectId(String projectId);
}
