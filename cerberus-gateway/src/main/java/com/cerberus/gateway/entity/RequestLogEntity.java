package com.cerberus.gateway.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "request_log")
public class RequestLogEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "common_name")
    private String commonName;

    @Column(name = "route")
    private String route;

    @Column(name = "layer_result")
    private String layerResult;

    @Column(name = "status_code")
    private Integer statusCode;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    public RequestLogEntity() {}

    public RequestLogEntity(String commonName, String route, String layerResult, int statusCode) {
        this.commonName = commonName;
        this.route = route;
        this.layerResult = layerResult;
        this.statusCode = statusCode;
        this.createdAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public String getCommonName() { return commonName; }
    public String getRoute() { return route; }
    public String getLayerResult() { return layerResult; }
    public Integer getStatusCode() { return statusCode; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
