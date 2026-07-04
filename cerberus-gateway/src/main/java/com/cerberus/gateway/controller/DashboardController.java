package com.cerberus.gateway.controller;

import com.cerberus.gateway.entity.RequestLogEntity;
import com.cerberus.gateway.service.RequestLogService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/request-logs")
public class DashboardController {

    private final RequestLogService requestLogService;

    public DashboardController(RequestLogService requestLogService) {
        this.requestLogService = requestLogService;
    }

    @GetMapping
    public List<Map<String, Object>> getLogs() {
        return requestLogService.getRecentLogs().stream()
                .map(log -> Map.<String, Object>of(
                        "identity", log.getCommonName() != null ? log.getCommonName() : "unknown",
                        "path", log.getRoute(),
                        "result", log.getLayerResult(),
                        "statusCode", log.getStatusCode(),
                        "timestamp", log.getCreatedAt() != null ? log.getCreatedAt().toString() : ""
                ))
                .collect(Collectors.toList());
    }
}
