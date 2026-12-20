package com.archvizon.repository;

import com.archvizon.entity.Organization;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface OrganizationRepository extends MongoRepository<Organization, String> {

    Optional<Organization> findByOwnerId(String ownerId);

    Optional<Organization> findByContactEmail(String contactEmail);

    Optional<Organization> findByMemberIdsContaining(String memberId);

    boolean existsByIdAndOwnerId(String id, String ownerId);
}
