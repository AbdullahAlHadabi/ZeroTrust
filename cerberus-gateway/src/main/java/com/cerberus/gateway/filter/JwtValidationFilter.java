package com.cerberus.gateway.filter;

import com.cerberus.gateway.entity.CertificateEntity;
import com.cerberus.gateway.repository.CertificateRepository;
import com.cerberus.gateway.repository.ServicePermissionRepository;
import com.cerberus.gateway.service.JwtService;
import com.cerberus.gateway.service.RateLimitService;
import com.cerberus.gateway.service.RequestLogService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

@Component
public class JwtValidationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtValidationFilter.class);

    private final JwtService jwtService;
    private final RateLimitService rateLimitService;
    private final RequestLogService requestLogService;
    private final CertificateRepository certificateRepository;
    private final ServicePermissionRepository permissionRepository;

    public JwtValidationFilter(JwtService jwtService, RateLimitService rateLimitService,
                               RequestLogService requestLogService,
                               CertificateRepository certificateRepository,
                               ServicePermissionRepository permissionRepository) {
        this.jwtService = jwtService;
        this.rateLimitService = rateLimitService;
        this.requestLogService = requestLogService;
        this.certificateRepository = certificateRepository;
        this.permissionRepository = permissionRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI();

        if (path.startsWith("/auth/") || path.startsWith("/dashboard") || path.startsWith("/api/request-logs")) {
            filterChain.doFilter(request, response);
            return;
        }

        String authHeader = request.getHeader("Authorization");

        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            requestLogService.record("unknown", path, request.getMethod(), "no-jwt", 401);
            writeError(response, 401, "Missing or malformed Authorization header");
            return;
        }

        String token = authHeader.substring(7);

        if (!jwtService.isValid(token)) {
            requestLogService.record("unknown", path, request.getMethod(), "bad-jwt", 401);
            writeError(response, 401, "Invalid or expired JWT");
            return;
        }

        String subject = jwtService.getSubject(token);

        Optional<CertificateEntity> certOpt = certificateRepository.findById(subject);
        if (certOpt.isEmpty()) {
            requestLogService.record(subject, path, request.getMethod(), "cert-not-in-db", 403);
            writeError(response, 403, "Certificate not registered in system");
            return;
        }

        if (certOpt.get().isRevoked()) {
            requestLogService.record(subject, path, request.getMethod(), "cert-revoked", 403);
            writeError(response, 403, "Certificate has been revoked");
            return;
        }

        if (path.startsWith("/api/users/") || path.startsWith("/api/payments/")) {
            if (!permissionRepository.existsByCommonNameAndAllowedRoute(subject, path)) {
                requestLogService.record(subject, path, request.getMethod(), "no-permission", 403);
                writeError(response, 403, "No permission for route: " + path);
                return;
            }
        }

        if (!rateLimitService.tryConsume(subject)) {
            requestLogService.record(subject, path, request.getMethod(), "rate-limited", 429);
            writeError(response, 429, "Rate limit exceeded for identity: " + subject);
            return;
        }

        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                subject, null, List.of(new SimpleGrantedAuthority("ROLE_CLIENT")));
        SecurityContextHolder.getContext().setAuthentication(auth);

        log.debug("Authenticated request from {} to {}", subject, path);

        filterChain.doFilter(request, response);

        if (response.getStatus() >= 200 && response.getStatus() < 300) {
            requestLogService.record(subject, path, request.getMethod(), "allowed", response.getStatus());
        }
    }

    private void writeError(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.getWriter().write("{\"error\":\"" + message + "\"}");
    }
}
