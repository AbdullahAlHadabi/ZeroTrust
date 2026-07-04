# Cerberus — Zero-Trust API Gateway with Oracle XE

## Architecture

Cerberus is a zero-trust API gateway built in Java 17 / Spring Boot 3.3.5 that sits in front of backend services. Every request must pass **four independent layers of verification** before reaching any protected resource:

```
Client ──[mTLS]──> ──[JWT]──> ──[DB: Revocation]──> ──[DB: Permissions]──> ──[Rate Limit]──> Backend
         Layer 1     Layer 2       Layer 3                  Layer 4             Layer 5
```

An Oracle XE 21c database backs the system with persistent state — certificate revocation, per-identity route authorization, and a permanent audit log. Decisions aren't just "valid cert = allowed forever" — they're checked live against data that can change at any time.

### Layer 1: mTLS (Mutual TLS)
- The gateway requires every client to present a certificate signed by the **Cerberus Root CA**
- Configured via `server.ssl.client-auth=need` in Spring Boot
- The server truststore contains only our CA cert — certs from any other CA are rejected at the TLS handshake level

### Layer 2: JWT (JSON Web Token)
- After mTLS succeeds, the client can request a short-lived JWT from `/auth/token`
- The JWT's subject is extracted from the **client certificate's CN** — not from any header
- Protected routes (`/api/**`) require a valid, non-expired JWT in the `Authorization: Bearer` header

### Layer 3: Certificate Revocation (Database)
- Every client cert is registered in the `certificates` table on first use
- On **every request**, even with a valid JWT, the gateway checks if the cert has been revoked
- A DBA can revoke a cert at any time: `UPDATE certificates SET revoked = 1 WHERE common_name = 'alice-service'`
- The revocation takes effect immediately — even tokens that were issued before the revocation are rejected

### Layer 4: Route Permissions (Database)
- The `service_permissions` table maps each identity (CN) to allowed routes
- Before proxying to a backend, the gateway checks if the identity has permission for the requested route
- No matching permission = 403, even with a valid cert + JWT

### Layer 5: Identity-Based Rate Limiting
- Rate limits are keyed by the **JWT subject** (which came from the cert CN)
- Uses Bucket4j with a fixed-interval refill strategy
- NOT keyed by IP address or any client-supplied header

### Audit Log (Database)
- Every request outcome — allowed or blocked, and at which layer — is logged to the `request_log` table
- The dashboard reads live from this table
- This is a permanent record, not in-memory

## How This Improves on Sentinel

Sentinel used **IP-based rate limiting** with `X-Forwarded-For` header parsing. An attacker could spoof the header to bypass limits.

Cerberus keys every control to a **cryptographically verified identity** backed by a database:
- Can't spoof identity (requires CA-signed cert)
- Can't bypass rate limits (keyed to cert CN, not IP)
- Can't use a cert after revocation (checked live against DB)
- Can't access unauthorized routes (checked against DB permissions)
- Every action is permanently audited (written to Oracle)

## Database Schema (Oracle XE)

```sql
certificates(common_name PK, serial_number, issued_at, expires_at, revoked)
service_permissions(id PK, common_name FK, allowed_route)
request_log(id PK, common_name, route, layer_result, status_code, created_at)
```

## Project Structure

```
cerberus-gateway/
├── certs/                          # Certificate generation scripts
├── src/main/java/com/cerberus/gateway/
│   ├── CerberusGatewayApplication.java
│   ├── config/SecurityConfig.java
│   ├── controller/
│   │   ├── AuthController.java             # /auth/token (registers cert, checks revocation)
│   │   ├── BackendController.java          # /api/users/me, /api/payments/balance
│   │   └── DashboardController.java        # /api/request-logs (reads from Oracle)
│   ├── entity/
│   │   ├── CertificateEntity.java
│   │   ├── ServicePermissionEntity.java
│   │   └── RequestLogEntity.java
│   ├── filter/JwtValidationFilter.java     # JWT + revocation + permissions + rate limit
│   ├── repository/
│   │   ├── CertificateRepository.java
│   │   ├── ServicePermissionRepository.java
│   │   └── RequestLogRepository.java
│   └── service/
│       ├── JwtService.java
│       ├── RateLimitService.java
│       └── RequestLogService.java          # DB-backed (not in-memory)
├── src/main/resources/
│   ├── application.yml
│   ├── db/migration/
│   │   ├── V1__init_schema.sql
│   │   └── V2__seed_permissions.sql
│   └── static/dashboard.html
├── attack-scripts/
├── PROJECT_SUMMARY.md
├── RUN_AND_VERIFY.md
└── pom.xml
```

## Technology Stack

- **Java 17**, **Spring Boot 3.3.5** (Web, Security, Data JPA)
- **JJWT 0.12.6** — JWT creation and validation
- **Bucket4j 8.7.0** — Token bucket rate limiting
- **Oracle XE 21c** (via `gvenzl/oracle-xe:21-slim` Docker image)
- **Flyway** — Schema migrations
- **OpenSSL** — Certificate generation and testing
