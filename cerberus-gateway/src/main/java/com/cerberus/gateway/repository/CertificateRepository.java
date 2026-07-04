package com.cerberus.gateway.repository;

import com.cerberus.gateway.entity.CertificateEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CertificateRepository extends JpaRepository<CertificateEntity, String> {
}
