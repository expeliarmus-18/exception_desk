package com.exceptiondesk.backend.repository;

import com.exceptiondesk.backend.entity.User;
import com.exceptiondesk.backend.entity.UserRole;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {
    Optional<User> findByEmail(String email);
    List<User> findAllByOrderByEmailAsc();
    Page<User> findByRoleAndActiveTrue(UserRole role, Pageable pageable);
}
