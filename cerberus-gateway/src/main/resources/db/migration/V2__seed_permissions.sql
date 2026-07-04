INSERT INTO certificates (common_name, serial_number, issued_at, expires_at, revoked)
VALUES ('alice-service', 'seed-001', SYSTIMESTAMP, SYSTIMESTAMP + 365, 0);

INSERT INTO certificates (common_name, serial_number, issued_at, expires_at, revoked)
VALUES ('bob-service', 'seed-002', SYSTIMESTAMP, SYSTIMESTAMP + 365, 0);

INSERT INTO service_permissions (common_name, allowed_route) VALUES ('alice-service', '/api/users/me');
INSERT INTO service_permissions (common_name, allowed_route) VALUES ('alice-service', '/api/payments/balance');
INSERT INTO service_permissions (common_name, allowed_route) VALUES ('bob-service', '/api/users/me');
