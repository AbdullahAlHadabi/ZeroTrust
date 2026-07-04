package com.cerberus.gateway.repository;

import com.cerberus.gateway.entity.RequestLogEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface RequestLogRepository extends JpaRepository<RequestLogEntity, Long> {
    List<RequestLogEntity> findTop50ByOrderByCreatedAtDesc();
}
