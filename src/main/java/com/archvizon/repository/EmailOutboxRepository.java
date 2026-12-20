package com.archvizon.repository;

import com.archvizon.entity.EmailOutbox;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public interface EmailOutboxRepository extends MongoRepository<EmailOutbox, String> {

    List<EmailOutbox> findByStatusAndNextRetryAtLessThanEqualOrderByNextRetryAtAsc(
        String status,
        Instant now,
        Pageable pageable
    );
}
