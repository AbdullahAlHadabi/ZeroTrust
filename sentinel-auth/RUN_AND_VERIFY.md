# Sentinel Auth — Run and Verify Guide

## Prerequisites

- Docker Desktop running
- Java 17+ on PATH (`java -version`)
- Maven 3.8+ on PATH (`mvn -version`)
- Python 3.8+ with pip (for attack scripts)
- curl (for endpoint verification)

---

## 1. Start the Database

```bash
cd sentinel-auth/
docker compose up -d
```

Wait for Oracle to be ready (takes 2–3 minutes on first run):

```bash
docker logs -f sentinel-oracle
# Wait until you see:
# #########################
# DATABASE IS READY TO USE!
# #########################
# (Ctrl+C to stop following)
```

Verify:
```bash
docker ps
# sentinel-oracle  Up X minutes (healthy)
```

---

## 2. Build and Run the Backend

```bash
cd sentinel-auth/
mvn clean compile          # must say BUILD SUCCESS
mvn spring-boot:run
```

Expected startup lines (no red/ERROR):
```
Tomcat started on port 8080 (http)
Started SentinelAuthApplication in X.XXX seconds
```

Hibernate will print `create table users (...)` on first run.

---

## 3. Verify Endpoints

### Register a user
```bash
curl -i -X POST http://localhost:8080/api/auth/register \
  -H "Content-Type: application/json" \
  -d '{"username":"testuser","password":"TestPass1!","role":"USER"}'
# Expect: HTTP/1.1 201
# Body: {"token":null,"username":"testuser","role":"USER","message":"User registered successfully"}
```

### Login and get JWT
```bash
curl -s -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"testuser","password":"TestPass1!"}' | grep token
# Expect: "token":"eyJhbGciOiJIUzI1NiJ9..."   ← must start with HS256 header
```

Decode the token (no tools needed — base64 the middle segment):
```bash
TOKEN=<paste token here>
echo $TOKEN | cut -d'.' -f1 | base64 -d   # → {"alg":"HS256"}
echo $TOKEN | cut -d'.' -f2 | base64 -d   # → {"sub":"testuser","role":"USER","iat":...,"exp":...}
```

### Duplicate username
```bash
curl -i -X POST http://localhost:8080/api/auth/register \
  -H "Content-Type: application/json" \
  -d '{"username":"testuser","password":"TestPass1!","role":"USER"}'
# Expect: HTTP/1.1 409,  "message":"Username is already taken"
```

### Wrong password
```bash
curl -i -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"testuser","password":"WrongPass!!"}'
# Expect: HTTP/1.1 401,  "message":"Invalid credentials"
```

---

## 4. Verify Security Behaviors

### Account Lockout (5 fails → 30-min lock)

```bash
# Register a fresh user for this test
curl -s -X POST http://localhost:8080/api/auth/register \
  -H "Content-Type: application/json" \
  -d '{"username":"lockme","password":"LockPass1!","role":"USER"}'

# 5 wrong attempts
for i in 1 2 3 4 5; do
  curl -s -X POST http://localhost:8080/api/auth/login \
    -H "Content-Type: application/json" \
    -d '{"username":"lockme","password":"WrongPass!!"}'
  echo " <-- attempt $i"
done

# 6th attempt with CORRECT password — must be 423 LOCKED
curl -i -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -H "X-Forwarded-For: 192.168.100.1" \
  -d '{"username":"lockme","password":"LockPass1!"}'
# Expect: HTTP/1.1 423
# Body: "message":"Account is locked due to too many failed attempts"
```

Confirm in Oracle DB:
```bash
docker exec sentinel-oracle bash -c "echo \"SELECT username, failed_attempts, locked_until FROM users WHERE username='lockme';\" | sqlplus -s sentinel_app/AppPassword123@localhost/XEPDB1"
# Expect: FAILED_ATTEMPTS=5, LOCKED_UNTIL=<timestamp 30min from now>
```

### IP Rate Limiting (10 attempts in 15 min → 429)

```bash
# Fire 11 failed logins rapidly from one IP
for i in $(seq 1 11); do
  curl -s -w "Attempt $i: HTTP %{http_code}\n" \
    -X POST http://localhost:8080/api/auth/login \
    -H "Content-Type: application/json" \
    -d '{"username":"nonexistent","password":"WrongPass!!"}'
done
# Expect: attempts 1-10 return 401; attempt 11 returns 429
# (If IP is already blocked from earlier, ALL return 429 — that is correct)
```

Check blocked-ips endpoint:
```bash
curl -s http://localhost:8080/api/auth/blocked-ips
# Expect: [{"ipAddress":"0:0:0:0:0:0:0:1","recentAttempts":11}]
```

### SQL Injection Detection

```bash
# Tautology payload — must return 400 "Invalid input detected"
curl -i -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -H "X-Forwarded-For: 10.0.0.1" \
  -d '{"username":"'"'"' OR '"'"'1'"'"'='"'"'1","password":"validpass123"}'
# Expect: HTTP/1.1 400
# Body: "message":"Invalid input detected"

# UNION SELECT payload
curl -i -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -H "X-Forwarded-For: 10.0.0.2" \
  -d '{"username":"'"'"' UNION SELECT NULL--","password":"validpass123"}'
# Expect: HTTP/1.1 400

# DROP TABLE payload
curl -i -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -H "X-Forwarded-For: 10.0.0.3" \
  -d '{"username":"'"'"'; DROP TABLE users--","password":"validpass123"}'
# Expect: HTTP/1.1 400
```

### No Session Cookie

```bash
curl -i -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"testuser","password":"TestPass1!"}' | grep -i "set-cookie"
# Expect: (no output — no JSESSIONID, no session cookie of any kind)
```

### BCrypt in Database

```bash
docker exec sentinel-oracle bash -c "echo \"SELECT username, password FROM users WHERE ROWNUM <= 5;\" | sqlplus -s sentinel_app/AppPassword123@localhost/XEPDB1"
# Expect: all password values begin with $2a$10$
```

---

## 5. Open the Dashboard

```
http://localhost:8080/dashboard.html
```

- Green pulsing dot in top-right = connected
- Run any login attempts above and watch rows appear within 2 seconds
- No page refresh needed

---

## 6. Run the Attack Scripts (Python 3 required)

```bash
cd sentinel-auth/attack-scripts/
pip install -r requirements.txt
```

### Brute-force (demonstrates lockout triggering)
```bash
python brute_force.py \
  --url http://BACKEND_IP:8080/api/auth/login \
  --username YOUR_TEST_USERNAME \
  --delay 0.1
# Watch the dashboard — after 5 failures the account locks.
# Remaining attempts show 423 LOCKED or 429 IP_BLOCKED in the dashboard.
```

### SQL injection probe (demonstrates SQLi detection)
```bash
python sqli_probe.py \
  --url http://BACKEND_IP:8080/api/auth/login \
  --username testuser \
  --inject username \
  --delay 0.2
# Every payload with a matching pattern returns HTTP 400 [LEN DIFF].
# Dashboard shows ATTACK badge for each blocked attempt.
```

---

## 7. SQL Developer / sqlplus Connection Settings

| Setting | Value |
|---------|-------|
| Host | localhost |
| Port | 1521 |
| Service name | XEPDB1 |
| Username | sentinel_app |
| Password | AppPassword123 |

JDBC URL: `jdbc:oracle:thin:@localhost:1521/XEPDB1`

---

## End-to-End Demo Command Sequence

```bash
# 1. Start database
cd sentinel-auth/ && docker compose up -d
docker logs sentinel-oracle | grep "DATABASE IS READY"   # wait for this

# 2. Start backend (in a separate terminal)
mvn spring-boot:run

# 3. Open dashboard in browser
# http://localhost:8080/dashboard.html

# 4. Register a demo user
curl -s -X POST http://localhost:8080/api/auth/register \
  -H "Content-Type: application/json" \
  -d '{"username":"demouser","password":"DemoPass1!","role":"USER"}'

# 5. Successful login → watch green row appear on dashboard
curl -s -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"demouser","password":"DemoPass1!"}'

# 6. Lock the account → watch FAIL rows then LOCKED row
# (X-Forwarded-For is honored here because localhost is in auth.proxy.trusted-ips)
for i in 1 2 3 4 5; do
  curl -s -X POST http://localhost:8080/api/auth/login \
    -H "Content-Type: application/json" \
    -d '{"username":"demouser","password":"WrongPass!!"}'
done
curl -s -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -H "X-Forwarded-For: 1.2.3.4" \
  -d '{"username":"demouser","password":"DemoPass1!"}'

# 7. SQL injection → watch ATTACK badge on dashboard
# (X-Forwarded-For is honored here because localhost is in auth.proxy.trusted-ips)
curl -s -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -H "X-Forwarded-For: 5.6.7.8" \
  -d '{"username":"'"'"' OR '"'"'1'"'"'='"'"'1","password":"validpass123"}'

# 8. Run brute force from Kali (triggers both lockout and IP block)
python attack-scripts/brute_force.py \
  --url http://BACKEND_IP:8080/api/auth/login \
  --username YOUR_TEST_USERNAME \
  --delay 0.1

# 9. Run SQLi probe from Kali
python attack-scripts/sqli_probe.py \
  --url http://BACKEND_IP:8080/api/auth/login \
  --username YOUR_TEST_USERNAME \
  --inject username \
  --delay 0.2

# 10. Inspect DB for BCrypt hashes
docker exec sentinel-oracle bash -c \
  "echo \"SELECT username, password, failed_attempts FROM users;\" | \
   sqlplus -s sentinel_app/AppPassword123@localhost/XEPDB1"
```
