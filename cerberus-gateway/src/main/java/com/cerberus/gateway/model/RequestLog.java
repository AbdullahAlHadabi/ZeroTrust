package com.cerberus.gateway.model;

import java.time.Instant;

public class RequestLog {

    private final String identity;
    private final String path;
    private final String method;
    private final String result;
    private final int statusCode;
    private final Instant timestamp;

    public RequestLog(String identity, String path, String method, String result, int statusCode) {
        this.identity = identity;
        this.path = path;
        this.method = method;
        this.result = result;
        this.statusCode = statusCode;
        this.timestamp = Instant.now();
    }

    public String getIdentity() { return identity; }
    public String getPath() { return path; }
    public String getMethod() { return method; }
    public String getResult() { return result; }
    public int getStatusCode() { return statusCode; }
    public Instant getTimestamp() { return timestamp; }
}
