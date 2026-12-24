package com.exceptiondesk.backend.repository;

import com.exceptiondesk.backend.entity.BusinessOrder;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;

public interface BusinessOrderRepository extends JpaRepository<BusinessOrder, UUID> {

}
