package com.archvizon.repository;

import com.archvizon.entity.Comment;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface CommentRepository extends MongoRepository<Comment, String> {

    List<Comment> findByProjectIdOrderByCreatedAtAsc(String projectId);

    List<Comment> findByProjectIdAndIsInternalFalseOrderByCreatedAtAsc(String projectId);

    List<Comment> findByProjectIdAndDeliverableIdOrderByCreatedAtAsc(String projectId, String deliverableId);

    List<Comment> findByProjectIdAndDeliverableIdAndIsInternalFalseOrderByCreatedAtAsc(String projectId, String deliverableId);

    void deleteByProjectId(String projectId);
}
