package com.cerberus.gateway.service;

import com.cerberus.gateway.entity.RequestLogEntity;
import com.cerberus.gateway.repository.RequestLogRepository;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class RequestLogService {

    private final RequestLogRepository requestLogRepository;

    public RequestLogService(RequestLogRepository requestLogRepository) {
        this.requestLogRepository = requestLogRepository;
    }

    public void record(String identity, String path, String method, String result, int statusCode) {
        RequestLogEntity entity = new RequestLogEntity(identity, path, result, statusCode);
        requestLogRepository.save(entity);
    }

    public List<RequestLogEntity> getRecentLogs() {
        return requestLogRepository.findTop50ByOrderByCreatedAtDesc();
    }
}
