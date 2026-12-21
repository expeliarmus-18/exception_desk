package com.exceptiondesk.backend.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;

public interface BusinessOrderRepository extends JpaRepository<BusinessOrder, UUID> {

}
