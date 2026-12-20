package com.archvizon.repository;

import com.archvizon.entity.ClientInvite;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface ClientInviteRepository extends MongoRepository<ClientInvite, String> {

    Optional<ClientInvite> findByTokenHashAndAcceptedAtIsNull(String tokenHash);

    void deleteByProjectId(String projectId);
}
