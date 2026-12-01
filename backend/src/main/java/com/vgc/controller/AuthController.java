package com.vgc.controller;

import com.vgc.dto.AuthRequest;
import com.vgc.dto.AuthResponse;
import com.vgc.security.ClientIp;
import com.vgc.security.SlidingWindowLimiter;
import com.vgc.service.ActivityLogService;
import com.vgc.service.AuthService;
import com.vgc.service.SystemSettingService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final ActivityLogService activityLogService;
    private final SystemSettingService systemSettingService;

    public AuthController(AuthService authService, ActivityLogService activityLogService,
                          SystemSettingService systemSettingService) {
        this.authService = authService;
        this.activityLogService = activityLogService;
        this.systemSettingService = systemSettingService;
    }

    @GetMapping("/registration-open")
    public Map<String, Boolean> registrationOpen() {
        return Map.of("open", systemSettingService.isRegistrationOpen());
    }

    // 아이디 찾기 5회/10분, 로그인 실패 10회/10분 (IP 당, 인메모리)
    private static final long WINDOW_MS = 10 * 60 * 1000L;
    private final SlidingWindowLimiter findIdLimiter = new SlidingWindowLimiter(5, WINDOW_MS);
    private final SlidingWindowLimiter loginFailLimiter = new SlidingWindowLimiter(10, WINDOW_MS);

    private static ResponseEntity<?> tooMany() {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .body(Map.of("message", "요청이 너무 많습니다. 잠시 후 다시 시도해주세요."));
    }

    @GetMapping("/find-id")
    public ResponseEntity<?> findId(@RequestParam String name, HttpServletRequest httpRequest) {
        if (!findIdLimiter.tryAcquire(getClientIp(httpRequest))) {
            return tooMany();
        }
        try {
            List<Map<String, String>> results = authService.findLoginIdsByName(name);
            return ResponseEntity.ok(Map.of("results", results));
        } catch (RuntimeException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/register")
    public ResponseEntity<?> register(@RequestBody AuthRequest request, HttpServletRequest httpRequest) {
        try {
            AuthResponse response = authService.register(
                    request.getEmail(), request.getPassword(), request.getNickname(), request.getName(),
                    request.getBirthMonth(), request.getBirthDay());
            activityLogService.logRegister(request.getEmail(), request.getNickname());
            return ResponseEntity.ok(response);
        } catch (RuntimeException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody AuthRequest request, HttpServletRequest httpRequest) {
        String ip = getClientIp(httpRequest);
        if (loginFailLimiter.isBlocked(ip)) {
            return tooMany();
        }
        try {
            AuthResponse response = authService.login(request.getEmail(), request.getPassword());
            activityLogService.logLogin(request.getEmail(), ip);
            return ResponseEntity.ok(response);
        } catch (RuntimeException e) {
            loginFailLimiter.record(ip);
            activityLogService.logLoginFailed(request.getEmail(), ip);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "아이디 또는 비밀번호를 확인해주세요."));
        }
    }

    private String getClientIp(HttpServletRequest request) {
        return ClientIp.of(request);
    }
}
