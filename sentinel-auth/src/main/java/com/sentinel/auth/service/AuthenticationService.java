package com.sentinel.auth.service;

import com.sentinel.auth.model.Role;
import com.sentinel.auth.model.User;
import com.sentinel.auth.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

@Service
public class AuthenticationService {

    private static final List<Pattern> SQL_INJECTION_PATTERNS = List.of(
            Pattern.compile("['\";].*\\b(OR|AND)\\b.*[=<>].*['\";]", Pattern.CASE_INSENSITIVE | Pattern.DOTALL),
            Pattern.compile("\\bUNION\\s+.*\\bSELECT\\b", Pattern.CASE_INSENSITIVE | Pattern.DOTALL),
            Pattern.compile("\\b(DROP|ALTER|TRUNCATE|EXEC|EXECUTE|xp_cmdshell)\\s+", Pattern.CASE_INSENSITIVE),
            Pattern.compile("(['\"])--.*$", Pattern.MULTILINE),
            Pattern.compile("['\"]\\s*/\\*.*\\*/\\s*['\"]?", Pattern.DOTALL),
            Pattern.compile(";\\s*\\b(DELETE|DROP|UPDATE|INSERT|SELECT|ALTER|EXEC|EXECUTE)\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("'.*\\bOR\\b.*'.*\\bOR\\b", Pattern.CASE_INSENSITIVE)
    );

    private final ConcurrentHashMap<String, List<Instant>> ipAttempts = new ConcurrentHashMap<>();

    @Value("${auth.lockout.max-attempts:5}")
    private int maxFailedAttempts;

    @Value("${auth.lockout.duration-minutes:30}")
    private long lockoutDurationMinutes;

    @Value("${auth.ip.max-attempts:10}")
    private int maxIpAttempts;

    @Value("${auth.ip.time-window-minutes:15}")
    private long ipTimeWindowMinutes;

    @Value("${auth.sql-injection.enabled:true}")
    private boolean sqlInjectionEnabled;

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public AuthenticationService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    public AuthenticationResult authenticate(String username, String password, String ipAddress) {
        AuthenticationResult result;

        if (ipAddress != null && isIpBlocked(ipAddress)) {
            result = AuthenticationResult.failure(AuthenticationResult.FailureReason.IP_BLOCKED,
                    "IP address is temporarily blocked");
        } else if (sqlInjectionEnabled && containsSqlInjection(username)) {
            recordIpAttempt(ipAddress);
            result = AuthenticationResult.failure(AuthenticationResult.FailureReason.SQL_INJECTION,
                    "Invalid input detected");
        } else {
            Optional<User> userOpt = userRepository.findByUsername(username);
            if (userOpt.isEmpty()) {
                recordIpAttempt(ipAddress);
                result = AuthenticationResult.failure(
                        AuthenticationResult.FailureReason.INVALID_CREDENTIALS,
                        "Invalid credentials");
            } else {
                User user = userOpt.get();
                if (user.isLocked()) {
                    result = AuthenticationResult.failure(
                            AuthenticationResult.FailureReason.ACCOUNT_LOCKED,
                            "Account is locked due to too many failed attempts");
                } else if (!passwordEncoder.matches(password, user.getPassword())) {
                    recordIpAttempt(ipAddress);
                    handleFailedLogin(user);
                    result = AuthenticationResult.failure(
                            AuthenticationResult.FailureReason.INVALID_CREDENTIALS,
                            "Invalid credentials");
                } else {
                    resetFailedLogin(user);
                    result = AuthenticationResult.success(user);
                }
            }
        }

        recordAttempt(username, ipAddress, result);
        return result;
    }

    public AuthenticationResult register(String username, String password, Role role) {
        if (userRepository.existsByUsername(username)) {
            return AuthenticationResult.failure(
                    AuthenticationResult.FailureReason.USERNAME_TAKEN,
                    "Username is already taken");
        }

        if (sqlInjectionEnabled && containsSqlInjection(username)) {
            return AuthenticationResult.failure(
                    AuthenticationResult.FailureReason.SQL_INJECTION,
                    "Invalid input detected");
        }

        String hashed = passwordEncoder.encode(password);
        User user = User.builder()
                .username(username)
                .password(hashed)
                .role(role)
                .failedAttempts(0)
                .lockedUntil(null)
                .build();

        userRepository.save(user);
        return new AuthenticationResult(true, null, "User registered", user);
    }

    private void handleFailedLogin(User user) {
        user.setFailedAttempts(user.getFailedAttempts() + 1);

        if (user.getFailedAttempts() >= maxFailedAttempts) {
            user.setLockedUntil(Instant.now().plus(Duration.ofMinutes(lockoutDurationMinutes)));
        }

        userRepository.save(user);
    }

    private void resetFailedLogin(User user) {
        user.setFailedAttempts(0);
        user.setLockedUntil(null);
        userRepository.save(user);
    }

    boolean containsSqlInjection(String input) {
        if (input == null || input.isBlank()) {
            return false;
        }
        for (Pattern pattern : SQL_INJECTION_PATTERNS) {
            if (pattern.matcher(input).find()) {
                return true;
            }
        }
        return false;
    }

    boolean isIpBlocked(String ipAddress) {
        List<Instant> attempts = ipAttempts.get(ipAddress);
        if (attempts == null || attempts.isEmpty()) {
            return false;
        }

        Instant windowStart = Instant.now().minus(Duration.ofMinutes(ipTimeWindowMinutes));
        List<Instant> recent = attempts.stream()
                .filter(t -> !t.isBefore(windowStart))
                .toList();

        if (recent.isEmpty()) {
            ipAttempts.remove(ipAddress);
            return false;
        }

        if (recent.size() < maxIpAttempts) {
            return false;
        }

        ipAttempts.put(ipAddress, new ArrayList<>(recent));
        return true;
    }

    private void recordIpAttempt(String ipAddress) {
        if (ipAddress == null) return;

        List<Instant> attempts = ipAttempts.computeIfAbsent(ipAddress, k -> new ArrayList<>());
        attempts.add(Instant.now());

        Instant windowStart = Instant.now().minus(Duration.ofMinutes(ipTimeWindowMinutes));
        attempts.removeIf(t -> t.isBefore(windowStart));

        if (attempts.size() > maxIpAttempts * 2) {
            ipAttempts.put(ipAddress, new ArrayList<>(attempts.subList(
                    attempts.size() - maxIpAttempts, attempts.size())));
        }
    }

    public record LoginAttempt(String timestamp, String username, String ipAddress,
                                boolean success, String failureReason, String message) {}

    private static final int MAX_ATTEMPTS_HISTORY = 100;
    private final LinkedList<LoginAttempt> recentAttempts = new LinkedList<>();

    private void recordAttempt(String username, String ipAddress, AuthenticationResult result) {
        String reason = result.failureReason() != null ? result.failureReason().name() : null;
        LoginAttempt attempt = new LoginAttempt(
                Instant.now().toString(), username, ipAddress,
                result.success(), reason, result.message());

        synchronized (recentAttempts) {
            recentAttempts.addFirst(attempt);
            if (recentAttempts.size() > MAX_ATTEMPTS_HISTORY) {
                recentAttempts.removeLast();
            }
        }
    }

    public List<LoginAttempt> getRecentAttempts() {
        synchronized (recentAttempts) {
            return List.copyOf(recentAttempts);
        }
    }

    public List<BlockedIpEntry> getBlockedIps() {
        Instant windowStart = Instant.now().minus(Duration.ofMinutes(ipTimeWindowMinutes));
        return ipAttempts.entrySet().stream()
                .map(entry -> {
                    long count = entry.getValue().stream()
                            .filter(t -> !t.isBefore(windowStart))
                            .count();
                    return Map.entry(entry.getKey(), (int) count);
                })
                .filter(e -> e.getValue() >= maxIpAttempts)
                .map(e -> new BlockedIpEntry(e.getKey(), e.getValue()))
                .toList();
    }

    public record BlockedIpEntry(String ipAddress, int recentAttempts) {}

    public record AuthenticationResult(boolean success, FailureReason failureReason, String message, User user) {

        public enum FailureReason {
            IP_BLOCKED,
            SQL_INJECTION,
            INVALID_CREDENTIALS,
            ACCOUNT_LOCKED,
            USERNAME_TAKEN
        }

        static AuthenticationResult success(User user) {
            return new AuthenticationResult(true, null, "Authenticated", user);
        }

        static AuthenticationResult failure(FailureReason reason, String message) {
            return new AuthenticationResult(false, reason, message, null);
        }
    }
}
