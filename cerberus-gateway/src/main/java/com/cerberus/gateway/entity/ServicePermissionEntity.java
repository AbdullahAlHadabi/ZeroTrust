package com.cerberus.gateway.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "service_permissions")
public class ServicePermissionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "common_name", nullable = false)
    private String commonName;

    @Column(name = "allowed_route", nullable = false)
    private String allowedRoute;

    public ServicePermissionEntity() {}

    public ServicePermissionEntity(String commonName, String allowedRoute) {
        this.commonName = commonName;
        this.allowedRoute = allowedRoute;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getCommonName() { return commonName; }
    public void setCommonName(String commonName) { this.commonName = commonName; }
    public String getAllowedRoute() { return allowedRoute; }
    public void setAllowedRoute(String allowedRoute) { this.allowedRoute = allowedRoute; }
}
