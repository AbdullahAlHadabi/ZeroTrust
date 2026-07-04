package com.cerberus.gateway.controller;

import com.cerberus.gateway.entity.CertificateEntity;
import com.cerberus.gateway.repository.CertificateRepository;
import com.cerberus.gateway.service.JwtService;
import com.cerberus.gateway.service.RequestLogService;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.cert.X509Certificate;
import java.time.LocalDateTime;
import java.util.Map;

@RestController
@RequestMapping("/auth")
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private final JwtService jwtService;
    private final RequestLogService requestLogService;
    private final CertificateRepository certificateRepository;

    public AuthController(JwtService jwtService, RequestLogService requestLogService,
                          CertificateRepository certificateRepository) {
        this.jwtService = jwtService;
        this.requestLogService = requestLogService;
        this.certificateRepository = certificateRepository;
    }

    @GetMapping("/token")
    public ResponseEntity<?> issueToken(HttpServletRequest request) {
        X509Certificate[] certs = (X509Certificate[]) request.getAttribute("jakarta.servlet.request.X509Certificate");

        if (certs == null || certs.length == 0) {
            requestLogService.record("unknown", "/auth/token", "GET", "no-cert", 403);
            return ResponseEntity.status(403).body(Map.of("error", "No client certificate present"));
        }

        X509Certificate clientCert = certs[0];
        String dn = clientCert.getSubjectX500Principal().getName();
        String cn = extractCN(dn);

        CertificateEntity existing = certificateRepository.findById(cn).orElse(null);
        if (existing != null && existing.isRevoked()) {
            requestLogService.record(cn, "/auth/token", "GET", "cert-revoked", 403);
            return ResponseEntity.status(403).body(Map.of("error", "Certificate has been revoked: " + cn));
        }

        if (existing == null) {
            CertificateEntity certEntity = new CertificateEntity(
                    cn,
                    clientCert.getSerialNumber().toString(),
                    LocalDateTime.now(),
                    clientCert.getNotAfter().toInstant().atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
            );
            certificateRepository.save(certEntity);
            log.info("Registered new certificate for CN={}", cn);
        }

        log.info("Issuing JWT for CN={}", cn);

        String token = jwtService.issueToken(cn);
        requestLogService.record(cn, "/auth/token", "GET", "token-issued", 200);

        return ResponseEntity.ok(Map.of(
                "token", token,
                "subject", cn,
                "type", "Bearer"
        ));
    }

    private String extractCN(String dn) {
        for (String part : dn.split(",")) {
            String trimmed = part.trim();
            if (trimmed.toUpperCase().startsWith("CN=")) {
                return trimmed.substring(3);
            }
        }
        return dn;
    }
}
