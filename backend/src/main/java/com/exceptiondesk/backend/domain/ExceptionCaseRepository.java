package com.exceptiondesk.backend.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.util.UUID;

public interface ExceptionCaseRepository extends JpaRepository<ExceptionCase, UUID> {
    Page<ExceptionCase> findByCreatedByOrAssignedTo(UUID creator, UUID assignee, Pageable page);
}
