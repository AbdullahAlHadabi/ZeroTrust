# Cerberus — Run and Verify

## Prerequisites

- Java 17+, Maven 3.8+, OpenSSL, Bash (Git Bash on Windows)
- Docker Desktop running (for Oracle XE)

## Step 1: Start Oracle XE

The Sentinel Oracle container is reused. If not running:
```bash
cd sentinel-auth
docker-compose up -d
# Wait ~2 minutes for Oracle to initialize
```

## Step 2: Create Cerberus Schema

```bash
docker exec sentinel-oracle bash -c "sqlplus -s sys/SysPassword123@XEPDB1 as sysdba <<'EOSQL'
CREATE USER cerberus_app IDENTIFIED BY \"SetAStrongPassword123\";
GRANT CONNECT, RESOURCE TO cerberus_app;
ALTER USER cerberus_app QUOTA UNLIMITED ON USERS;
SELECT username FROM all_users WHERE username = 'CERBERUS_APP';
EXIT;
EOSQL"
```

## Step 3: Generate Certificates

```bash
cd cerberus-gateway/certs
bash generate-all.sh
```

Verify:
```bash
openssl x509 -in certs/clients/alice-service/alice-service-cert.pem -noout -subject
# subject=C=US, ST=Security, L=ZeroTrust, O=Cerberus, OU=Client, CN=alice-service
```

## Step 4: Build and Start

```bash
cd cerberus-gateway
mvn package -DskipTests
java -jar target/cerberus-gateway-1.0.0.jar
```

Flyway will automatically create the schema tables on startup.

## Step 5: Verify Tables Were Created

```bash
docker exec sentinel-oracle bash -c "sqlplus -s cerberus_app/SetAStrongPassword123@XEPDB1 <<'EOSQL'
SELECT table_name FROM user_tables ORDER BY table_name;
EXIT;
EOSQL"
# Should show: CERTIFICATES, REQUEST_LOG, SERVICE_PERMISSIONS, FLYWAY_SCHEMA_HISTORY
```

## Step 6: Get a Token and Access Protected Endpoints

```bash
# Get token (alice-service)
TOKEN=$(echo "GET /auth/token HTTP/1.1
Host: localhost
Connection: close

" | openssl s_client -connect localhost:8443 \
  -cert certs/clients/alice-service/alice-service-cert.pem \
  -key certs/clients/alice-service/alice-service-key.pem \
  -quiet 2>/dev/null | grep -o '"token":"[^"]*"' | cut -d'"' -f4)

# Access /api/users/me (alice has permission)
echo "GET /api/users/me HTTP/1.1
Host: localhost
Authorization: Bearer $TOKEN
Connection: close

" | openssl s_client -connect localhost:8443 \
  -cert certs/clients/alice-service/alice-service-cert.pem \
  -key certs/clients/alice-service/alice-service-key.pem \
  -quiet 2>/dev/null
# → 200 {"authenticatedAs":"alice-service","endpoint":"/api/users/me",...}

# bob-service tries /api/payments/balance (bob has NO permission)
BOB_TOKEN=$(echo "GET /auth/token HTTP/1.1
Host: localhost
Connection: close

" | openssl s_client -connect localhost:8443 \
  -cert certs/clients/bob-service/bob-service-cert.pem \
  -key certs/clients/bob-service/bob-service-key.pem \
  -quiet 2>/dev/null | grep -o '"token":"[^"]*"' | cut -d'"' -f4)

echo "GET /api/payments/balance HTTP/1.1
Host: localhost
Authorization: Bearer $BOB_TOKEN
Connection: close

" | openssl s_client -connect localhost:8443 \
  -cert certs/clients/bob-service/bob-service-cert.pem \
  -key certs/clients/bob-service/bob-service-key.pem \
  -quiet 2>/dev/null
# → 403 {"error":"No permission for route: /api/payments/balance"}
```

## Step 7: SQL Developer Revocation Demo

This is the key demo showing the database drives live decisions.

### Before revocation — alice-service works
```bash
# Get token + access endpoint
TOKEN=$(...)  # same as Step 6
# → 200 OK
```

### DBA revokes the certificate
```bash
docker exec sentinel-oracle bash -c "sqlplus -s cerberus_app/SetAStrongPassword123@XEPDB1 <<'EOSQL'
UPDATE certificates SET revoked = 1 WHERE common_name = 'alice-service';
COMMIT;
SELECT common_name, revoked FROM certificates WHERE common_name = 'alice-service';
EXIT;
EOSQL"
# → alice-service  1
```

### After revocation — same cert, same token, now REJECTED
```bash
# Try to get a new token → 403
# Try with old token → 403 {"error":"Certificate has been revoked"}
```

The certificate is still cryptographically valid and unexpired — but the database says it's revoked, so the gateway rejects it. **This is the key difference from pure mTLS.**

### Check the audit log
```bash
docker exec sentinel-oracle bash -c "sqlplus -s cerberus_app/SetAStrongPassword123@XEPDB1 <<'EOSQL'
SELECT common_name, route, layer_result, status_code FROM request_log
ORDER BY created_at DESC FETCH FIRST 10 ROWS ONLY;
EXIT;
EOSQL"
```

## Step 8: Dashboard

Open `https://localhost:8443/dashboard.html` (requires client cert in browser).

Or query the API directly:
```bash
echo "GET /api/request-logs HTTP/1.1
Host: localhost
Connection: close

" | openssl s_client -connect localhost:8443 \
  -cert certs/clients/alice-service/alice-service-cert.pem \
  -key certs/clients/alice-service/alice-service-key.pem \
  -quiet 2>/dev/null
```

The dashboard reads live from the Oracle `request_log` table and auto-refreshes every 2 seconds.

## Step 9: Attack Scripts

```bash
cd attack-scripts

# Attack 1: No client cert → TLS alert 42
bash no_cert_test.sh

# Attack 2: Wrong CA cert → TLS alert 46
bash wrong_ca_test.sh

# Attack 3: Forged JWT → 401
bash forged_jwt_test.sh

# Attack 4: Rate limit flood → 429 at request #11
bash flood_test.sh
```

## End-to-End Demo Command Sequence

```bash
# 1. Ensure Oracle is running
docker ps | grep sentinel-oracle

# 2. Generate certs
cd cerberus-gateway/certs && bash generate-all.sh

# 3. Build and start
cd .. && mvn package -DskipTests -q
java -jar target/cerberus-gateway-1.0.0.jar &
sleep 20

# 4. Legitimate flow
TOKEN=$(echo "GET /auth/token HTTP/1.1
Host: localhost
Connection: close

" | openssl s_client -connect localhost:8443 \
  -cert certs/clients/alice-service/alice-service-cert.pem \
  -key certs/clients/alice-service/alice-service-key.pem \
  -quiet 2>/dev/null | grep -o '"token":"[^"]*"' | cut -d'"' -f4)

echo "GET /api/users/me HTTP/1.1
Host: localhost
Authorization: Bearer $TOKEN
Connection: close

" | openssl s_client -connect localhost:8443 \
  -cert certs/clients/alice-service/alice-service-cert.pem \
  -key certs/clients/alice-service/alice-service-key.pem \
  -quiet 2>/dev/null

# 5. Revoke and prove rejection
docker exec sentinel-oracle bash -c "sqlplus -s cerberus_app/SetAStrongPassword123@XEPDB1 <<'EOSQL'
UPDATE certificates SET revoked = 1 WHERE common_name = 'alice-service';
COMMIT;
EXIT;
EOSQL"

echo "GET /auth/token HTTP/1.1
Host: localhost
Connection: close

" | openssl s_client -connect localhost:8443 \
  -cert certs/clients/alice-service/alice-service-cert.pem \
  -key certs/clients/alice-service/alice-service-key.pem \
  -quiet 2>/dev/null
# → 403 {"error":"Certificate has been revoked: alice-service"}

# 6. Run attack scripts
cd attack-scripts
bash no_cert_test.sh
bash wrong_ca_test.sh
bash forged_jwt_test.sh
bash flood_test.sh

# 7. Check audit log
docker exec sentinel-oracle bash -c "sqlplus -s cerberus_app/SetAStrongPassword123@XEPDB1 <<'EOSQL'
SELECT common_name, route, layer_result, status_code FROM request_log
ORDER BY created_at DESC FETCH FIRST 15 ROWS ONLY;
EXIT;
EOSQL"
```
