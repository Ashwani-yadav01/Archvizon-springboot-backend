package com.archvizon.repository;

import com.archvizon.entity.Assignment;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AssignmentRepository extends MongoRepository<Assignment, String> {

    List<Assignment> findByProjectId(String projectId);

    List<Assignment> findByProjectIdOrderByCreatedAtDesc(String projectId);

    List<Assignment> findByAssignedTo(String assignedTo);

    boolean existsByProjectIdAndAssignedTo(String projectId, String assignedTo);

    Optional<Assignment> findByProjectIdAndAssignedToAndServiceRequestId(String projectId, String assignedTo, String serviceRequestId);

    Optional<Assignment> findByIdAndProjectId(String id, String projectId);

    long countByAssignedTo(String assignedTo);

    long countByAssignedToAndProjectIdIn(String assignedTo, List<String> projectIds);

    void deleteByAssignedToAndProjectIdIn(String assignedTo, List<String> projectIds);

    void deleteByProjectId(String projectId);
}
