package com.archvizon.repository;

import com.archvizon.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepository extends MongoRepository<User, String> {

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    Optional<User> findByResetPasswordToken(String resetPasswordToken);

    Optional<User> findByEmailVerificationToken(String emailVerificationToken);

    List<User> findByRoleIn(List<String> roles);

    List<User> findByRoleInAndAccountStatus(List<String> roles, String accountStatus);

    List<User> findByRoleInAndAccountStatusAndWorkspaceId(List<String> roles, String accountStatus, String workspaceId);

    List<User> findByRoleAndAccountStatus(String role, String accountStatus);

    List<User> findByRoleAndAccountStatusAndWorkspaceId(String role, String accountStatus, String workspaceId);

    Page<User> findByRole(String role, Pageable pageable);

    long countByWorkspaceIdAndAccountStatusNot(String workspaceId, String accountStatus);
}
