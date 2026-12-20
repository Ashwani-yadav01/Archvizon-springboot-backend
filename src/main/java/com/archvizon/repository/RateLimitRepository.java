package com.archvizon.repository;

import com.archvizon.entity.RateLimit;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface RateLimitRepository extends MongoRepository<RateLimit, String> {

    Optional<RateLimit> findByKey(String key);
}
