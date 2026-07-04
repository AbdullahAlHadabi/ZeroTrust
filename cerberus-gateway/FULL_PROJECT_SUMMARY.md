# CERBERUS — Zero-Trust API Gateway
## Complete Project Summary & Technical Documentation

---

## WHAT IS CERBERUS?

Cerberus is a **zero-trust API gateway** built in Java/Spring Boot that sits in front of backend services and enforces multiple layers of security verification on every single request. Unlike traditional firewalls that trust anything inside the network, Cerberus assumes **nothing is trusted** — every request must prove its identity at multiple layers before reaching any API endpoint.

The project was built as a successor to a prior project called "Sentinel" which had IP-based rate limiting that could be bypassed by spoofing X-Forwarded-For headers. Cerberus solves this by keying everything to **cryptographically verified identity** (certificate CN), not IP addresses or headers that can be faked.

---

## ARCHITECTURE OVERVIEW

```
Client Request
      |
      v
+--------------------------------------------------+
|  LAYER 1: mTLS (Mutual TLS)                      |
|  - Client MUST present a certificate              |
|  - Certificate MUST be signed by Cerberus CA      |
|  - Untrusted/wrong CA = TLS handshake fails       |
|  - No cert = TLS handshake fails                  |
+--------------------------------------------------+
      |
      v
+--------------------------------------------------+
|  LAYER 2: JWT Validation                          |
|  - Client must have a valid JWT (Bearer token)    |
|  - JWT is signed with HMAC-SHA384 secret key      |
|  - JWT contains subject = cert CN                 |
|  - Forged/expired/missing JWT = 401 Unauthorized  |
+--------------------------------------------------+
      |
      v
+--------------------------------------------------+
|  LAYER 3: Database Checks (Oracle XE)             |
|  - Certificate must be registered in DB           |
|  - Certificate must NOT be revoked                |
|  - Identity must have permission for this route   |
+--------------------------------------------------+
      |
      v
+--------------------------------------------------+
|  LAYER 4: Rate Limiting (Bucket4j)                |
|  - Token bucket per identity (cert CN)            |
|  - 10 requests per 1-minute window                |
|  - Keyed by verified identity, NOT by IP          |
|  - Cannot be bypassed by spoofing headers         |
+--------------------------------------------------+
      |
      v
+--------------------------------------------------+
|  Backend API Endpoints                            |
|  - GET /api/users/me                              |
|  - GET /api/payments/balance                      |
+--------------------------------------------------+

SEPARATE: Dashboard on port 8080 (HTTP, no mTLS)
- Shows live request log from Oracle DB
- Auto-refreshes every 2 seconds
```

---

## TECHNOLOGY STACK

| Component         | Technology                    | Purpose                                    |
|-------------------|-------------------------------|--------------------------------------------|
| Language          | Java 17                       | Core application                           |
| Framework         | Spring Boot 3.3.5             | Web server, dependency injection, security |
| Security          | Spring Security               | Filter chain, authentication               |
| mTLS              | TLS 1.3 + PKCS12 keystores   | Mutual TLS authentication                  |
| JWT Library       | JJWT 0.12.6                   | JWT creation and validation (HS384)        |
| Rate Limiting     | Bucket4j 8.7.0                | Token bucket algorithm                     |
| Database          | Oracle XE 21c                 | Certificate registry, permissions, audit   |
| DB Migration      | Flyway                        | Schema versioning and seed data            |
| ORM               | Spring Data JPA / Hibernate   | Database access                            |
| Build Tool        | Maven                         | Dependency management and build            |
| Certificates      | OpenSSL                       | CA, server, and client cert generation     |
| Dashboard         | HTML/CSS/JS (vanilla)         | Live monitoring UI                         |
| Testing           | Bash scripts + openssl        | Attack simulation scripts                  |

---

## PROJECT STRUCTURE (All Files)

```
cerberus-gateway/
|
+-- pom.xml                                    # Maven build config with all dependencies
+-- PROJECT_SUMMARY.md                         # Architecture documentation
+-- RUN_AND_VERIFY.md                          # Step-by-step verification guide
|
+-- certs/                                     # Certificate generation scripts + generated certs
|   +-- generate-ca.sh                         # Creates the Cerberus Root CA
|   +-- generate-server-cert.sh                # Creates server cert signed by CA
|   +-- generate-client-cert.sh                # Creates client certs (alice, bob)
|   +-- generate-untrusted-ca.sh               # Creates evil CA + cert for testing rejection
|   +-- generate-all.sh                        # Runs all generation scripts in order
|   +-- ca/                                    # Generated CA key + cert
|   +-- server/                                # Server keystore + truststore (PKCS12)
|   +-- clients/alice-service/                 # Alice's client cert + key
|   +-- clients/bob-service/                   # Bob's client cert + key
|   +-- untrusted/                             # Evil CA + evil client cert (for testing)
|
+-- attack-scripts/                            # Bash scripts that simulate attacks
|   +-- no_cert_test.sh                        # Attack 1: No client certificate
|   +-- wrong_ca_test.sh                       # Attack 2: Cert from untrusted CA
|   +-- forged_jwt_test.sh                     # Attack 3: Forged/fake JWT
|   +-- flood_test.sh                          # Attack 4: Rate limit flood
|
+-- src/main/java/com/cerberus/gateway/
|   +-- CerberusGatewayApplication.java        # Spring Boot main class
|   +-- config/
|   |   +-- SecurityConfig.java                # Spring Security filter chain config
|   |   +-- DashboardConnectorConfig.java      # Second Tomcat connector (port 8080 HTTP)
|   +-- filter/
|   |   +-- JwtValidationFilter.java           # Core security filter (Layers 2-4)
|   +-- controller/
|   |   +-- AuthController.java                # POST /auth/token - issues JWTs
|   |   +-- BackendController.java             # GET /api/users/me, /api/payments/balance
|   |   +-- DashboardController.java           # GET /api/request-logs - feeds dashboard
|   +-- service/
|   |   +-- JwtService.java                    # JWT creation and validation
|   |   +-- RateLimitService.java              # Bucket4j rate limiter
|   |   +-- RequestLogService.java             # Audit log service (writes to Oracle)
|   +-- entity/
|   |   +-- CertificateEntity.java             # JPA entity: certificates table
|   |   +-- ServicePermissionEntity.java       # JPA entity: service_permissions table
|   |   +-- RequestLogEntity.java              # JPA entity: request_log table
|   +-- repository/
|   |   +-- CertificateRepository.java         # JPA repository for certificates
|   |   +-- ServicePermissionRepository.java   # JPA repository for permissions
|   |   +-- RequestLogRepository.java          # JPA repository for request logs
|   +-- model/
|       +-- RequestLog.java                    # DTO for in-memory log representation
|
+-- src/main/resources/
    +-- application.yml                        # All configuration (SSL, JWT, DB, rate limit)
    +-- db/migration/
    |   +-- V1__init_schema.sql                # Creates tables: certificates, permissions, log
    |   +-- V2__seed_permissions.sql           # Seeds route permissions for alice and bob
    +-- static/
        +-- dashboard.html                     # Live monitoring dashboard (light theme)
```

---

## DETAILED FILE EXPLANATIONS

### 1. pom.xml — Maven Build Configuration

```xml
Parent: spring-boot-starter-parent 3.3.5
Java version: 17

Dependencies:
- spring-boot-starter-web        → Embedded Tomcat, REST endpoints, JSON
- spring-boot-starter-security   → Spring Security filter chain
- spring-boot-starter-data-jpa   → Hibernate ORM, database access
- jjwt-api/impl/jackson 0.12.6  → JWT token creation and validation
- bucket4j-core 8.7.0            → Token bucket rate limiting
- ojdbc11                        → Oracle database JDBC driver
- flyway-core                    → Database migration framework
- flyway-database-oracle         → Flyway Oracle support
```

**What it means**: This defines all the libraries the project needs. Spring Boot handles versioning of most dependencies. The key custom ones are JJWT (for JWT tokens), Bucket4j (for rate limiting), and Oracle JDBC driver.

---

### 2. application.yml — Main Configuration

```yaml
server:
  port: 8443                              # Main port (HTTPS with mTLS)
  ssl:
    enabled: true
    key-store: file:certs/server/server-keystore.p12      # Server's identity
    key-store-password: changeit
    key-store-type: PKCS12
    key-alias: server
    trust-store: file:certs/server/server-truststore.p12   # Which CAs to trust
    trust-store-password: changeit
    trust-store-type: PKCS12
    client-auth: need                     # REQUIRE client certificate (mTLS)

cerberus:
  jwt:
    secret: "c3rb3rus-g4t3w4y-s3cr3t-k3y-..."  # HMAC-SHA384 signing key (59 bytes)
    expiration-ms: 300000                        # JWT valid for 5 minutes
  rate-limit:
    max-requests: 10                      # 10 requests per window
    window-minutes: 1                     # 1 minute window
  dashboard:
    port: 8080                            # Dashboard on separate HTTP port

spring:
  datasource:
    url: jdbc:oracle:thin:@localhost:1521/XEPDB1
    username: cerberus_app
    password: SetAStrongPassword123
  jpa:
    hibernate:
      ddl-auto: validate                # Don't auto-create tables, just validate
  flyway:
    enabled: true
    locations: classpath:db/migration    # SQL migration files
    schemas: CERBERUS_APP
```

**What each part means**:
- `server.ssl.client-auth: need` — This is what makes it mTLS. The server REQUIRES every client to present a certificate. Without this, it's just regular TLS.
- `key-store` — Contains the server's own certificate (proves server identity to clients)
- `trust-store` — Contains the Cerberus CA cert (determines which client certs are accepted)
- `jwt.secret` — The symmetric key used to sign and verify JWTs. Must be at least 256 bits for HS384.
- `dashboard.port: 8080` — Separate HTTP port so browsers can access the dashboard without needing a client certificate.

---

### 3. CerberusGatewayApplication.java — Entry Point

```java
@SpringBootApplication
public class CerberusGatewayApplication {
    public static void main(String[] args) {
        SpringApplication.run(CerberusGatewayApplication.class, args);
    }
}
```

**What it means**: Standard Spring Boot main class. `@SpringBootApplication` enables auto-configuration, component scanning, and embedded Tomcat.

---

### 4. SecurityConfig.java — Spring Security Filter Chain

```java
@Configuration
@EnableWebSecurity
public class SecurityConfig {
    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())                    // No CSRF (stateless API)
            .sessionManagement(sm -> sm
                .sessionCreationPolicy(SessionCreationPolicy.STATELESS))  // No sessions
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/auth/token").permitAll()  // Token endpoint: no JWT needed
                .requestMatchers("/dashboard.html", "/api/request-logs").permitAll()  // Dashboard: open
                .requestMatchers("/api/**").authenticated()  // API endpoints: need JWT
                .anyRequest().permitAll()
            )
            .addFilterBefore(jwtValidationFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }
}
```

**What it means**:
- CSRF disabled because this is a stateless API (no cookies, no sessions)
- `/auth/token` is open because you need to get a token before you have one
- `/api/**` requires authentication (the JWT filter handles this)
- The custom `JwtValidationFilter` runs BEFORE Spring's default username/password filter

---

### 5. DashboardConnectorConfig.java — Dual-Port Setup

```java
@Configuration
public class DashboardConnectorConfig {
    @Value("${cerberus.dashboard.port:8080}")
    private int dashboardPort;

    @Bean
    public WebServerFactoryCustomizer<TomcatServletWebServerFactory> dashboardConnector() {
        return factory -> factory.addAdditionalTomcatConnectors(createDashboardConnector());
    }

    private Connector createDashboardConnector() {
        Connector connector = new Connector();
        connector.setPort(dashboardPort);
        connector.setSecure(false);    // Plain HTTP
        connector.setScheme("http");   // No TLS
        return connector;
    }
}
```

**What it means**: Port 8443 requires mTLS (client cert), so a normal browser can't access it. This adds a SECOND Tomcat connector on port 8080 that is plain HTTP — no certificate required. The dashboard and its API endpoint are served on this port so you can view it in Chrome/Firefox.

---

### 6. JwtValidationFilter.java — THE CORE SECURITY FILTER (Most Important File)

This is the heart of Cerberus. Every request to `/api/**` passes through this filter which enforces Layers 2-4:

```
Request arrives (mTLS already verified by Tomcat at Layer 1)
    |
    v
[1] Check Authorization header exists → 401 "no-jwt" if missing
    |
    v
[2] Validate JWT signature + expiration → 401 "bad-jwt" if invalid
    |
    v
[3] Look up subject (CN) in certificates table → 403 "cert-not-in-db" if missing
    |
    v
[4] Check if certificate is revoked → 403 "cert-revoked" if revoked
    |
    v
[5] Check route permissions → 403 "no-permission" if not allowed
    |
    v
[6] Check rate limit → 429 "rate-limited" if exceeded
    |
    v
[PASS] Set Spring Security authentication → forward to controller
    |
    v
[LOG] If response is 2xx → record "allowed" in audit log
```

**Key design decisions**:
- Rate limiting is keyed by `subject` (the CN from the certificate), NOT by IP address
- Every rejection is logged to the Oracle `request_log` table with the specific layer that rejected it
- The filter extracts identity from the JWT, which was originally extracted from the X509 certificate

---

### 7. AuthController.java — Token Issuance

```
GET /auth/token (requires valid client cert via mTLS)
    |
    v
Extract X509 certificate from request
    |
    v
Extract CN (Common Name) from certificate's subject DN
    |
    v
Check if cert is registered in DB → if not, register it
    |
    v
Check if cert is revoked → return 403 if yes
    |
    v
Issue JWT with subject = CN, signed with HMAC-SHA384
    |
    v
Return JSON: { "token": "...", "subject": "alice-service", "type": "Bearer" }
```

**What it means**: The token endpoint is the bridge between Layer 1 (mTLS) and Layer 2 (JWT). It takes the verified identity from the certificate and encodes it into a JWT that can be used for subsequent requests.

---

### 8. JwtService.java — JWT Creation & Validation

```java
@Service
public class JwtService {
    private final SecretKey key;           // HMAC-SHA384 key
    private final long expirationMs;       // 5 minutes (300000ms)

    public String issueToken(String subject) {
        return Jwts.builder()
                .subject(subject)          // CN from certificate
                .issuedAt(now)
                .expiration(expiry)
                .signWith(key, Jwts.SIG.HS384)  // Explicit HS384 algorithm
                .compact();
    }

    public Claims parseToken(String token) {
        return Jwts.parser()
                .verifyWith(key)           // Same key verifies
                .build()
                .parseSignedClaims(token)  // Throws if signature invalid
                .getPayload();
    }

    public boolean isValid(String token) {
        // Checks signature validity AND expiration
    }
}
```

**What it means**: Uses symmetric HMAC-SHA384 signing. The same secret key signs and verifies tokens. If someone forges a JWT with a different key, the signature won't match and it's rejected. The explicit `Jwts.SIG.HS384` prevents algorithm confusion attacks.

---

### 9. RateLimitService.java — Identity-Based Rate Limiting

```java
@Service
public class RateLimitService {
    private final ConcurrentHashMap<String, Bucket> buckets;  // One bucket per identity
    private final int maxRequests;       // 10
    private final Duration window;       // 1 minute

    public boolean tryConsume(String identity) {
        Bucket bucket = buckets.computeIfAbsent(identity, k -> newBucket());
        return bucket.tryConsume(1);     // Returns false if limit exceeded
    }

    private Bucket newBucket() {
        return Bucket.builder()
                .addLimit(limit -> limit
                    .capacity(maxRequests)           // 10 tokens
                    .refillIntervally(maxRequests, window))  // Refill all 10 every minute
                .build();
    }
}
```

**What it means**: Each identity (alice-service, bob-service) gets its own token bucket. The bucket holds 10 tokens and refills all 10 every minute. This uses `refillIntervally` (not greedy) which means tokens refill all at once at the end of the window, giving a clean cutoff at request #11.

**Why this matters**: The previous project "Sentinel" used IP-based rate limiting which could be bypassed by spoofing the X-Forwarded-For header. Cerberus keys rate limits to the cryptographically verified certificate CN — you cannot fake this without the private key.

---

### 10. RequestLogService.java — Audit Logging

```java
@Service
public class RequestLogService {
    public void record(String identity, String path, String method, String result, int statusCode) {
        RequestLogEntity entity = new RequestLogEntity(identity, path, result, statusCode);
        requestLogRepository.save(entity);  // Writes to Oracle request_log table
    }

    public List<RequestLogEntity> getRecentLogs() {
        return requestLogRepository.findTop50ByOrderByCreatedAtDesc();
    }
}
```

**What it means**: Every request (allowed or rejected) is permanently logged to Oracle. The dashboard reads the 50 most recent entries. This creates an immutable audit trail.

---

### 11. Entity Classes (JPA → Oracle Tables)

**CertificateEntity** → `certificates` table:
- `common_name` (PK) — The CN from the client certificate (e.g., "alice-service")
- `serial_number` — Certificate serial number
- `issued_at` / `expires_at` — Validity period
- `revoked` — 0 = active, 1 = revoked (immediate effect)

**ServicePermissionEntity** → `service_permissions` table:
- `id` (PK, auto-generated)
- `common_name` — Which identity
- `allowed_route` — Which route they can access (e.g., "/api/users/me")

**RequestLogEntity** → `request_log` table:
- `id` (PK, auto-generated)
- `common_name` — Who made the request
- `route` — What endpoint they tried to access
- `layer_result` — What happened: "allowed", "no-cert", "bad-jwt", "rate-limited", etc.
- `status_code` — HTTP status code returned
- `created_at` — Timestamp

---

### 12. SQL Migrations (Flyway)

**V1__init_schema.sql** — Creates the three tables:
```sql
CREATE TABLE certificates (
    common_name    VARCHAR2(255) PRIMARY KEY,
    serial_number  VARCHAR2(255),
    issued_at      TIMESTAMP,
    expires_at     TIMESTAMP,
    revoked        NUMBER(1) DEFAULT 0 NOT NULL
);

CREATE TABLE service_permissions (
    id             NUMBER GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    common_name    VARCHAR2(255) NOT NULL,
    allowed_route  VARCHAR2(500) NOT NULL,
    CONSTRAINT fk_perm_cert FOREIGN KEY (common_name) REFERENCES certificates(common_name),
    CONSTRAINT uq_perm UNIQUE (common_name, allowed_route)
);

CREATE TABLE request_log (
    id             NUMBER GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    common_name    VARCHAR2(255),
    route          VARCHAR2(500),
    layer_result   VARCHAR2(50),
    status_code    NUMBER,
    created_at     TIMESTAMP DEFAULT SYSTIMESTAMP
);
```

**V2__seed_permissions.sql** — Pre-registers certs and sets route permissions:
```sql
-- Pre-register alice and bob in certificates table
INSERT INTO certificates (common_name, ...) VALUES ('alice-service', ...);
INSERT INTO certificates (common_name, ...) VALUES ('bob-service', ...);

-- Route permissions
alice-service → /api/users/me        (allowed)
alice-service → /api/payments/balance (allowed)
bob-service   → /api/users/me        (allowed)
bob-service   → /api/payments/balance (NOT allowed → 403)
```

---

### 13. Certificate Generation Scripts

**generate-ca.sh** — Creates the Cerberus Root CA:
- 4096-bit RSA private key
- Self-signed X509 certificate valid for 10 years
- Subject: `CN=Cerberus Root CA, O=Cerberus, OU=Root CA`

**generate-server-cert.sh** — Creates the server's TLS certificate:
- 2048-bit RSA key
- CSR signed by Cerberus CA
- SAN: localhost + 127.0.0.1
- Packaged into PKCS12 keystore (server-keystore.p12)
- CA cert imported into truststore (server-truststore.p12)

**generate-client-cert.sh <name>** — Creates client certificates:
- One per service identity (alice-service, bob-service)
- Signed by Cerberus CA
- Extended Key Usage: clientAuth (not serverAuth)
- Packaged into PKCS12 for easy use

**generate-untrusted-ca.sh** — Creates an EVIL CA + cert for testing:
- Separate CA called "EvilCorp Rogue CA"
- Client cert signed by this evil CA
- Used to prove that the gateway rejects certs not signed by Cerberus CA

**generate-all.sh** — Runs all scripts in order to generate everything.

---

### 14. Attack Scripts (Security Verification)

**no_cert_test.sh** — Attack 1: No Client Certificate
- Connects WITHOUT presenting any client certificate
- Expected: TLS handshake fails (server requires mTLS)
- Proves: You cannot even reach the application layer without a valid cert

**wrong_ca_test.sh** — Attack 2: Wrong CA (Untrusted Certificate)
- Presents a certificate signed by "EvilCorp Rogue CA" (not Cerberus CA)
- Expected: TLS handshake fails (cert not in server's truststore)
- Proves: Only certificates signed by the Cerberus CA are accepted

**forged_jwt_test.sh** — Attack 3: Forged JWT with Valid Cert
- Uses alice-service's valid certificate (passes mTLS)
- But presents a garbage/fake/self-signed JWT
- Expected: mTLS passes, but JWT validation rejects (401)
- Tests three cases: garbage token, self-signed JWT, missing Authorization header
- Proves: Even with a valid cert, you need a properly signed JWT

**flood_test.sh** — Attack 4: Rate Limit Flood
- Uses valid cert + valid JWT (passes Layers 1 and 2)
- Sends 15 rapid requests (limit is 10)
- Expected: First 10 succeed (200), then 429 Too Many Requests
- Proves: Rate limiting works and is keyed by verified identity

---

### 15. dashboard.html — Live Monitoring Dashboard

- Served on port 8080 (plain HTTP, no mTLS required)
- Fetches `/api/request-logs` every 2 seconds
- Shows stats: Total Requests, Allowed, Blocked, Rate Limited
- Shows table: Time, Identity, Route, Result (color-coded), Status Code
- Light white/gray theme with color-coded result tags
- Result types shown: allowed, no-cert, untrusted-ca, no-jwt, bad-jwt, rate-limited, token-issued, cert-revoked, no-permission, cert-not-in-db

---

## COMMANDS TO RUN THE PROJECT

### Prerequisites
```bash
# 1. Start Oracle XE database (Docker)
docker start sentinel-oracle
# (Image: gvenzl/oracle-xe:21-slim, Port: 1521, Sys password: SysPassword123)
# (App user: cerberus_app, Password: SetAStrongPassword123, Service: XEPDB1)
```

### Generate Certificates
```bash
cd cerberus-gateway
# Using Git Bash on Windows:
bash certs/generate-all.sh
```

### Build and Run
```bash
cd cerberus-gateway
mvn package -DskipTests
java -jar target/cerberus-gateway-1.0.0.jar
```

### Run Attack Scripts (from PowerShell)
```powershell
cd "C:\Users\OMEN\Downloads\project F\cerberus-gateway"
& "C:\Program Files\Git\bin\bash.exe" attack-scripts/no_cert_test.sh
& "C:\Program Files\Git\bin\bash.exe" attack-scripts/wrong_ca_test.sh
& "C:\Program Files\Git\bin\bash.exe" attack-scripts/forged_jwt_test.sh
& "C:\Program Files\Git\bin\bash.exe" attack-scripts/flood_test.sh
```

### View Dashboard
```
http://localhost:8080/dashboard.html
```

### Manual Testing (using openssl s_client)
```bash
# Get a JWT token
echo "GET /auth/token HTTP/1.1
Host: localhost
Connection: close

" | openssl s_client -connect localhost:8443 \
    -cert certs/clients/alice-service/alice-service-cert.pem \
    -key certs/clients/alice-service/alice-service-key.pem \
    -quiet 2>/dev/null

# Use the token to access API
echo "GET /api/users/me HTTP/1.1
Host: localhost
Authorization: Bearer <TOKEN_HERE>
Connection: close

" | openssl s_client -connect localhost:8443 \
    -cert certs/clients/alice-service/alice-service-cert.pem \
    -key certs/clients/alice-service/alice-service-key.pem \
    -quiet 2>/dev/null
```

### Certificate Revocation Test (via SQL*Plus)
```sql
-- Connect as sysdba
docker exec -it sentinel-oracle sqlplus sys/SysPassword123@XEPDB1 as sysdba

-- Revoke alice-service's certificate
UPDATE cerberus_app.certificates SET revoked = 1 WHERE common_name = 'alice-service';
COMMIT;

-- Now alice-service cannot get new tokens (gets 403)
-- Re-enable:
UPDATE cerberus_app.certificates SET revoked = 0 WHERE common_name = 'alice-service';
COMMIT;
```

---

## KEY SECURITY PROPERTIES

1. **No identity spoofing**: Identity comes from X509 certificate CN, verified by TLS handshake. Cannot be faked without the CA's private key.

2. **No IP-based bypasses**: Rate limiting is keyed by certificate CN, not IP address or X-Forwarded-For header.

3. **Defense in depth**: Even if one layer is somehow compromised, the others still protect:
   - No cert? Blocked at Layer 1 (TLS)
   - Valid cert but no JWT? Blocked at Layer 2
   - Valid cert + valid JWT but revoked? Blocked at Layer 3 (DB)
   - Everything valid but too many requests? Blocked at Layer 4 (rate limit)

4. **Immutable audit trail**: Every request is logged to Oracle with identity, route, result, and timestamp.

5. **Short-lived tokens**: JWTs expire after 5 minutes. Even if stolen, they're useless after expiration.

6. **Certificate revocation**: Compromised certificates can be instantly revoked in the database, blocking all future requests.

7. **Route-level authorization**: Each identity can only access specific routes. alice-service can access payments, bob-service cannot.

---

## WHAT MAKES THIS DIFFERENT FROM TRADITIONAL API GATEWAYS

| Traditional Gateway          | Cerberus                                    |
|------------------------------|---------------------------------------------|
| Trusts internal network      | Trusts nothing (zero-trust)                 |
| API key or OAuth in header   | mTLS client certificate + JWT               |
| IP-based rate limiting       | Identity-based rate limiting (cert CN)      |
| Can be bypassed with headers | Cannot bypass without private key           |
| Logs in memory or files      | Permanent audit log in Oracle DB            |
| No cert revocation           | Instant revocation via database             |
| Single security layer        | 4 independent layers of verification        |
