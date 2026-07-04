-- =============================================================
--  SENTINEL AUTH + CERBERUS GATEWAY
--  Full copy-paste ready queries for Oracle SQL Developer
--  Run each section separately
-- =============================================================


-- ************************************************************
-- STEP 1: INSERT SAMPLE DATA (run once)
-- ************************************************************

INSERT INTO request_log (common_name, route, layer_result, status_code, created_at)
SELECT 'alice-service', '/api/users/me', 'PASSED', 200, SYSTIMESTAMP - NUMTODSINTERVAL(LEVEL * 10, 'MINUTE')
FROM DUAL CONNECT BY LEVEL <= 15;

INSERT INTO request_log (common_name, route, layer_result, status_code, created_at)
SELECT 'alice-service', '/api/payments/balance', 'PASSED', 200, SYSTIMESTAMP - NUMTODSINTERVAL(LEVEL * 20, 'MINUTE')
FROM DUAL CONNECT BY LEVEL <= 10;

INSERT INTO request_log (common_name, route, layer_result, status_code, created_at)
SELECT 'bob-service', '/api/users/me', 'PASSED', 200, SYSTIMESTAMP - NUMTODSINTERVAL(LEVEL * 15, 'MINUTE')
FROM DUAL CONNECT BY LEVEL <= 8;

INSERT INTO request_log (common_name, route, layer_result, status_code, created_at)
SELECT 'unknown-service', '/api/admin/config', 'DENIED', 403, SYSTIMESTAMP - NUMTODSINTERVAL(LEVEL * 5, 'MINUTE')
FROM DUAL CONNECT BY LEVEL <= 5;

INSERT INTO request_log (common_name, route, layer_result, status_code, created_at)
SELECT 'bob-service', '/api/payments/balance', 'DENIED', 403, SYSTIMESTAMP - NUMTODSINTERVAL(LEVEL * 8, 'MINUTE')
FROM DUAL CONNECT BY LEVEL <= 3;

COMMIT;


-- ************************************************************
-- QUERY 1: Security Audit — Locked-out Users Report
-- ************************************************************

SELECT
    username,
    role,
    failed_attempts,
    locked_until,
    CASE
        WHEN locked_until IS NULL              THEN 'ACTIVE'
        WHEN locked_until > SYSTIMESTAMP       THEN 'LOCKED'
        ELSE 'RECOVERED'
    END AS account_status,
    CASE
        WHEN failed_attempts >= 3 THEN 'HIGH RISK'
        WHEN failed_attempts >= 1 THEN 'MONITOR'
        ELSE 'CLEAN'
    END AS risk_level
FROM users
ORDER BY failed_attempts DESC;


-- ************************************************************
-- QUERY 2: Certificate Health Dashboard
-- ************************************************************

SELECT
    common_name,
    serial_number,
    issued_at,
    expires_at,
    CASE WHEN revoked = 1 THEN 'REVOKED' ELSE 'VALID' END AS cert_status,
    TRUNC(expires_at) - TRUNC(SYSTIMESTAMP) AS days_until_expiry,
    CASE
        WHEN revoked = 1                                    THEN 'REVOKED'
        WHEN expires_at < SYSTIMESTAMP                      THEN 'EXPIRED'
        WHEN expires_at < SYSTIMESTAMP + INTERVAL '30' DAY  THEN 'EXPIRING SOON'
        ELSE 'HEALTHY'
    END AS health
FROM certificates
ORDER BY
    CASE revoked WHEN 1 THEN 0 ELSE 1 END,
    expires_at ASC;


-- ************************************************************
-- QUERY 3: Permission Matrix — Who Can Access What
-- ************************************************************

SELECT
    c.common_name,
    CASE WHEN c.revoked = 1 THEN 'NO' ELSE 'YES' END AS is_active,
    COUNT(sp.id) AS route_count,
    LISTAGG(sp.allowed_route, ', ') WITHIN GROUP (ORDER BY sp.allowed_route) AS allowed_routes
FROM certificates c
LEFT JOIN service_permissions sp ON c.common_name = sp.common_name
GROUP BY c.common_name, c.revoked
ORDER BY route_count DESC;


-- ************************************************************
-- QUERY 4: Traffic Analysis — Success Rate by Route
-- ************************************************************

SELECT
    common_name,
    route,
    COUNT(*) AS total_requests,
    SUM(CASE WHEN status_code BETWEEN 200 AND 299 THEN 1 ELSE 0 END) AS success_count,
    SUM(CASE WHEN status_code BETWEEN 400 AND 499 THEN 1 ELSE 0 END) AS client_errors,
    SUM(CASE WHEN status_code BETWEEN 500 AND 599 THEN 1 ELSE 0 END) AS server_errors,
    ROUND(
        SUM(CASE WHEN status_code BETWEEN 200 AND 299 THEN 1 ELSE 0 END)
        / COUNT(*) * 100, 2
    ) AS success_rate_pct
FROM request_log
GROUP BY common_name, route
ORDER BY total_requests DESC;


-- ************************************************************
-- QUERY 5: Hourly Traffic Heatmap (PIVOT)
-- ************************************************************

SELECT *
FROM (
    SELECT
        common_name,
        EXTRACT(HOUR FROM created_at) AS hour_of_day
    FROM request_log
)
PIVOT (
    COUNT(*) FOR hour_of_day IN (
        0 AS H00, 1 AS H01, 2 AS H02, 3 AS H03,
        4 AS H04, 5 AS H05, 6 AS H06, 7 AS H07,
        8 AS H08, 9 AS H09, 10 AS H10, 11 AS H11,
        12 AS H12, 13 AS H13, 14 AS H14, 15 AS H15,
        16 AS H16, 17 AS H17, 18 AS H18, 19 AS H19,
        20 AS H20, 21 AS H21, 22 AS H22, 23 AS H23
    )
)
ORDER BY common_name;


-- ************************************************************
-- QUERY 6: Security Pipeline Breakdown (ROLLUP)
-- ************************************************************

SELECT
    NVL(common_name, '--- ALL SERVICES ---') AS common_name,
    NVL(layer_result, '--- ALL LAYERS ---')  AS layer_result,
    COUNT(*) AS request_count
FROM request_log
GROUP BY ROLLUP(common_name, layer_result)
ORDER BY common_name NULLS LAST, layer_result NULLS LAST;


-- ************************************************************
-- QUERY 7: Denied Access — Intrusion Detection
-- ************************************************************

SELECT
    common_name,
    route,
    COUNT(*) AS denied_count,
    MIN(created_at) AS first_attempt,
    MAX(created_at) AS last_attempt,
    ROUND(
        (MAX(created_at) - MIN(created_at)) * 24 * 60, 2
    ) AS time_span_minutes,
    RANK() OVER (ORDER BY COUNT(*) DESC) AS threat_rank
FROM request_log
WHERE layer_result LIKE '%DENIED%' OR status_code IN (401, 403)
GROUP BY common_name, route
HAVING COUNT(*) >= 1
ORDER BY denied_count DESC;


-- ************************************************************
-- QUERY 8: Full Cross-Service Security Report (UNION ALL)
-- ************************************************************

SELECT 'AUTH' AS layer, username AS entity,
       TO_CHAR(failed_attempts) AS metric,
       CASE WHEN locked_until > SYSTIMESTAMP THEN 'LOCKED' ELSE 'OK' END AS status
FROM users
WHERE failed_attempts > 0

UNION ALL

SELECT 'CERT' AS layer, common_name AS entity,
       TO_CHAR(TRUNC(expires_at) - TRUNC(SYSTIMESTAMP)) || ' days' AS metric,
       CASE
           WHEN revoked = 1 THEN 'REVOKED'
           WHEN expires_at < SYSTIMESTAMP THEN 'EXPIRED'
           ELSE 'VALID'
       END AS status
FROM certificates

UNION ALL

SELECT 'GATEWAY' AS layer, common_name AS entity,
       TO_CHAR(COUNT(*)) || ' requests' AS metric,
       TO_CHAR(
           ROUND(SUM(CASE WHEN status_code >= 400 THEN 1 ELSE 0 END) / COUNT(*) * 100, 1)
       ) || '% errors' AS status
FROM request_log
GROUP BY common_name

ORDER BY layer, entity;


-- ************************************************************
-- QUERY 9: Certificate Expiry Forecast (next 90 days)
-- ************************************************************

SELECT
    common_name,
    expires_at,
    TRUNC(expires_at) - TRUNC(SYSTIMESTAMP) AS days_left,
    CASE
        WHEN expires_at < SYSTIMESTAMP + INTERVAL '7' DAY  THEN 'URGENT: Renew now'
        WHEN expires_at < SYSTIMESTAMP + INTERVAL '30' DAY THEN 'WARNING: Renew soon'
        WHEN expires_at < SYSTIMESTAMP + INTERVAL '90' DAY THEN 'PLANNED: Schedule renewal'
        ELSE 'OK'
    END AS action_required
FROM certificates
WHERE revoked = 0
ORDER BY expires_at;
