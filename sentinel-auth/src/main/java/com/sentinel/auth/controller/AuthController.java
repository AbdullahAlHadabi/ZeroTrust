package com.sentinel.auth.controller;

import com.sentinel.auth.dto.AuthResponse;
import com.sentinel.auth.dto.LoginRequest;
import com.sentinel.auth.dto.RegisterRequest;
import com.sentinel.auth.security.JwtUtil;
import com.sentinel.auth.service.AuthenticationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.Set;
import java.util.HashSet;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private final AuthenticationService authService;
    private final JwtUtil jwtUtil;
    private final Set<String> trustedProxies;

    public AuthController(AuthenticationService authService,
                          JwtUtil jwtUtil,
                          @Value("${auth.proxy.trusted-ips}") String trustedProxyIps) {
        this.authService = authService;
        this.jwtUtil = jwtUtil;
        this.trustedProxies = new HashSet<>(Arrays.asList(trustedProxyIps.split(",")));
    }

    @PostMapping("/register")
    public ResponseEntity<?> register(@Valid @RequestBody RegisterRequest request) {
        var result = authService.register(request.username(), request.password(), request.role());

        if (!result.success()) {
            log.warn("REGISTER_FAILED [user={}] [reason={}]",
                    request.username(), result.failureReason());
            return switch (result.failureReason()) {
                case USERNAME_TAKEN -> ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(new AuthResponse(null, null, null, result.message()));
                case SQL_INJECTION -> ResponseEntity.status(HttpStatus.BAD_REQUEST)
                        .body(new AuthResponse(null, null, null, result.message()));
                default -> ResponseEntity.status(HttpStatus.BAD_REQUEST)
                        .body(new AuthResponse(null, null, null, result.message()));
            };
        }

        log.info("REGISTER_SUCCESS [user={}] [role={}]", result.user().getUsername(), result.user().getRole());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new AuthResponse(null, result.user().getUsername(), result.user().getRole(),
                        "User registered successfully"));
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest request,
                                   HttpServletRequest httpRequest) {
        String ipAddress = getClientIp(httpRequest);
        var result = authService.authenticate(request.username(), request.password(), ipAddress);

        if (!result.success()) {
            log.warn("LOGIN_FAILED [user={}] [ip={}] [reason={}]",
                    request.username(), ipAddress, result.failureReason());
            return switch (result.failureReason()) {
                case IP_BLOCKED -> ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                        .body(new AuthResponse(null, null, null, result.message()));
                case SQL_INJECTION -> ResponseEntity.status(HttpStatus.BAD_REQUEST)
                        .body(new AuthResponse(null, null, null, result.message()));
                case ACCOUNT_LOCKED -> ResponseEntity.status(HttpStatus.LOCKED)
                        .body(new AuthResponse(null, null, null, result.message()));
                case INVALID_CREDENTIALS -> ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                        .body(new AuthResponse(null, null, null, result.message()));
                default -> ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                        .body(new AuthResponse(null, null, null, result.message()));
            };
        }

        String token = jwtUtil.generateToken(result.user().getUsername(), result.user().getRole().name());
        log.info("LOGIN_SUCCESS [user={}] [ip={}]", request.username(), ipAddress);
        return ResponseEntity.ok(new AuthResponse(token, result.user().getUsername(),
                result.user().getRole(), "Authenticated"));
    }

    @GetMapping("/attempts")
    public ResponseEntity<?> getRecentAttempts() {
        return ResponseEntity.ok(authService.getRecentAttempts());
    }

    @GetMapping("/blocked-ips")
    public ResponseEntity<?> getBlockedIps() {
        return ResponseEntity.ok(authService.getBlockedIps());
    }

    private String getClientIp(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        if (trustedProxies.contains(remoteAddr)) {
            String xf = request.getHeader("X-Forwarded-For");
            if (xf != null && !xf.isBlank()) {
                return xf.split(",")[0].trim();
            }
        }
        return remoteAddr;
    }
}
