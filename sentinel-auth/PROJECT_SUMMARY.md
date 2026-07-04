# Sentinel Auth — Project Summary

## What It Is

Sentinel Auth is a Spring Boot 3.3.5 REST API that demonstrates real-time active attack defenses. It exposes a login/register flow backed by Oracle XE 21c, protects it with multiple layers of security, and streams every auth event to a live browser dashboard.

## Stack

| Layer | Technology |
|-------|-----------|
| Framework | Spring Boot 3.3.5 |
| Language | Java 17 |
| Security | Spring Security 6 + custom JWT filter |
| JWT | JJWT 0.12.6 — HS256, 24h expiry |
| Password hashing | BCrypt (strength 10) |
| Database | Oracle XE 21c (Docker — gvenzl/oracle-xe:21-slim) |
| ORM | Spring Data JPA / Hibernate 6 |
| JDBC driver | ojdbc11 |
| Build | Maven 3 |
| Frontend | Single-page dashboard.html (vanilla JS, polls every 2s) |
| Attack scripts | Python 3 + requests |

## Project Structure

```
sentinel-auth/
  pom.xml
  docker-compose.yml
  src/main/java/com/sentinel/auth/
    SentinelAuthApplication.java        Entry point (@SpringBootApplication)
    config/SecurityConfig.java          Spring Security filter chain (STATELESS, JWT)
    controller/AuthController.java      REST endpoints
    dto/AuthResponse.java               Response record: token, username, role, message
    dto/LoginRequest.java               Request record: username, password (@Valid)
    dto/RegisterRequest.java            Request record: username, password, role (@Valid)
    model/Role.java                     Enum: USER, ADMIN
    model/User.java                     JPA entity (@Table "users") with lockout fields
    repository/UserRepository.java      JpaRepository + findByUsername, existsByUsername
    security/JwtAuthenticationFilter.java  OncePerRequestFilter — Bearer token extraction
    security/JwtUtil.java               generate / validate / decode JWT (HS256)
    service/AuthenticationService.java  Core logic: auth, register, lockout, rate limit, SQLi
  src/main/resources/
    application.yml                     DB, JWT, lockout, rate-limit config
    static/dashboard.html               Live monitoring UI
    static/favicon.ico                  Browser tab icon
  attack-scripts/
    requirements.txt                    pip install -r requirements.txt
    brute_force.py                      Dictionary brute-force against login endpoint
    sqli_probe.py                       SQL injection probe against login endpoint
```

## REST API

| Method | Path | Auth | Description |
|--------|------|------|-------------|
| POST | /api/auth/register | Public | Register user → 201 |
| POST | /api/auth/login | Public | Login → 200 + JWT, or 401/423/429/400 |
| GET | /api/auth/attempts | Public | Last 100 login attempts (in-memory) |
| GET | /api/auth/blocked-ips | Public | Currently rate-limited IPs (in-memory) |

## Active Defenses

### 1. Account Lockout
- **Threshold:** 5 consecutive failed logins
- **Duration:** 30 minutes (configurable: `auth.lockout.duration-minutes`)
- **Storage:** `failed_attempts` + `locked_until` columns in Oracle DB (survives restart)
- **Response:** HTTP 423 with `"Account is locked due to too many failed attempts"`

### 2. IP Rate Limiting
- **Threshold:** 10 failed attempts in a 15-minute sliding window
- **Storage:** In-memory `ConcurrentHashMap<IP, List<Instant>>` (resets on restart)
- **Response:** HTTP 429 with `"IP address is temporarily blocked"`
- **Note:** Checked before account lockout; all requests from that IP are blocked
- **Proxy-aware:** X-Forwarded-For only honored from `auth.proxy.trusted-ips` (prevents spoofing)

### 3. SQL Injection Detection
Applied to the `username` field on both `/register` and `/login`. Seven regex patterns:

| # | Pattern | Catches |
|---|---------|---------|
| 1 | `['";].*\b(OR|AND)\b.*[=<>].*['";]` | Tautology: `' OR '1'='1` |
| 2 | `\bUNION\s+.*\bSELECT\b` | Union-based: `' UNION SELECT NULL--` |
| 3 | `\b(DROP|ALTER|TRUNCATE|EXEC|xp_cmdshell)\s+` | DDL/exec: `DROP TABLE` |
| 4 | `(['"]) --.*$` | Inline comment: `admin'--` |
| 5 | `['"]\s*/\*.*\*/\s*['"]*` | Block comment: `'/*comment*/` |
| 6 | `;\s*\b(DELETE|DROP|UPDATE|INSERT|SELECT|...)\b` | Stacked queries: `'; DELETE FROM` |
| 7 | `'.*\bOR\b.*'.*\bOR\b` | Chained OR: `' OR x' OR '` |

- **Response:** HTTP 400 with `"Invalid input detected"` (does not reveal which pattern matched)

### 4. JWT Authentication
- Algorithm: HS256 (explicitly set — not auto-selected from key length)
- Expiry: 24 hours (`auth.expiration-ms: 86400000`)
- Payload claims: `sub` (username), `role` (USER/ADMIN), `iat`, `exp`
- Authority in Spring Security context: `ROLE_USER` or `ROLE_ADMIN`
- Sessions: `SessionCreationPolicy.STATELESS` — no JSESSIONID cookie ever issued

### 5. Password Hashing
- BCrypt with strength 10 (Spring Security default)
- All stored hashes begin with `$2a$10$` — verified in Oracle DB

## Configuration (application.yml)

```yaml
jwt:
  secret-key: "s3nt1n3l-4uth-s3cr3t-k3y-m1n1mum-256-b1ts-l0ng-f0r-hs256"
  expiration-ms: 86400000        # 24 hours

auth:
  sql-injection.enabled: true
  lockout:
    max-attempts: 5
    duration-minutes: 30
  ip:
    max-attempts: 10
    time-window-minutes: 15

spring:
  datasource:
    url: jdbc:oracle:thin:@localhost:1521/XEPDB1
    username: sentinel_app
    password: AppPassword123
```

## Dashboard

Open `http://localhost:8080/dashboard.html` in any browser. No login required.

- **Login Attempts table:** every auth event with timestamp, username, IP, status badge (OK / FAIL / LOCKED / BLOCKED / ATTACK), and message
- **Blocked IPs table:** IPs currently over the rate-limit threshold
- Polls both endpoints every 2 seconds; green dot = connected, red = backend down
- Color coding: green row = success, red = failure, dark red = blocked/locked, purple = SQL injection attack
