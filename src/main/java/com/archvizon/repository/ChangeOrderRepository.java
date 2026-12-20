package com.archvizon.repository;

import com.archvizon.entity.ChangeOrder;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ChangeOrderRepository extends MongoRepository<ChangeOrder, String> {

    List<ChangeOrder> findByProjectIdOrderByCreatedAtDesc(String projectId);

    List<ChangeOrder> findByProjectIdAndStatus(String projectId, String status);

    Optional<ChangeOrder> findByIdAndProjectId(String id, String projectId);

    void deleteByProjectId(String projectId);
}
