package com.cerberus.gateway.service;

import io.github.bucket4j.Bucket;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class RateLimitService {

    private static final Logger log = LoggerFactory.getLogger(RateLimitService.class);

    private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final int maxRequests;
    private final Duration window;

    public RateLimitService(
            @Value("${cerberus.rate-limit.max-requests}") int maxRequests,
            @Value("${cerberus.rate-limit.window-minutes}") int windowMinutes) {
        this.maxRequests = maxRequests;
        this.window = Duration.ofMinutes(windowMinutes);
    }

    public boolean tryConsume(String identity) {
        Bucket bucket = buckets.computeIfAbsent(identity, k -> newBucket());
        boolean consumed = bucket.tryConsume(1);
        if (!consumed) {
            log.warn("Rate limit exceeded for identity: {}", identity);
        }
        return consumed;
    }

    public long getRemaining(String identity) {
        Bucket bucket = buckets.get(identity);
        if (bucket == null) return maxRequests;
        return bucket.getAvailableTokens();
    }

    private Bucket newBucket() {
        return Bucket.builder()
                .addLimit(limit -> limit.capacity(maxRequests).refillIntervally(maxRequests, window))
                .build();
    }
}
