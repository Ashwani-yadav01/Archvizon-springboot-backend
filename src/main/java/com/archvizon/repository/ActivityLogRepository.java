package com.archvizon.repository;

import com.archvizon.entity.ActivityLog;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ActivityLogRepository extends MongoRepository<ActivityLog, String> {

    List<ActivityLog> findTop20ByProjectIdOrderByTimestampDesc(String projectId);

    List<ActivityLog> findByProjectIdOrderByTimestampDesc(String projectId);

    List<ActivityLog> findByProjectIdAndActionInOrderByTimestampDesc(String projectId, List<String> actions, Pageable pageable);

    void deleteByProjectId(String projectId);
}
