package com.cerberus.gateway.repository;

import com.cerberus.gateway.entity.ServicePermissionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ServicePermissionRepository extends JpaRepository<ServicePermissionEntity, Long> {
    List<ServicePermissionEntity> findByCommonName(String commonName);
    boolean existsByCommonNameAndAllowedRoute(String commonName, String allowedRoute);
}
