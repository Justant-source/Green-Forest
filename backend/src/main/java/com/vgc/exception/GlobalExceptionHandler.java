package com.vgc.exception;

import com.vgc.service.ActivityLogService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Map;
import java.util.LinkedHashMap;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger SYSTEM = LoggerFactory.getLogger("SYSTEM");

    private final ActivityLogService activityLogService;

    public GlobalExceptionHandler(ActivityLogService activityLogService) {
        this.activityLogService = activityLogService;
    }

    @ExceptionHandler(ProfileIncompleteException.class)
    public ResponseEntity<Map<String, String>> handleProfileIncomplete(ProfileIncompleteException e) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("code", "PROFILE_INCOMPLETE");
        body.put("message", e.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> handleResponseStatus(ResponseStatusException e) {
        HttpStatus status = HttpStatus.resolve(e.getStatusCode().value());
        if (status != null && status.is5xxServerError()) {
            activityLogService.logSystemError("HTTP_" + status.value(), e.getReason(), e);
        } else if (status != null && status.is4xxClientError()
                && status != HttpStatus.NOT_FOUND && status != HttpStatus.UNAUTHORIZED && status != HttpStatus.FORBIDDEN) {
            SYSTEM.warn("[HTTP_{}] {}", status.value(), e.getReason());
        }
        return ResponseEntity.status(e.getStatusCode())
                .body(Map.of("message", e.getReason() != null ? e.getReason() : "오류가 발생했습니다"));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Map<String, String>> handleNoResource(NoResourceFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "요청한 경로를 찾을 수 없습니다"));
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<Map<String, String>> handleRuntime(RuntimeException e) {
        activityLogService.logSystemError("RUNTIME_ERROR", e.getMessage(), e);
        String message = isUserFacingMessage(e) ? e.getMessage() : "서버 오류가 발생했습니다";
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("message", message));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, String>> handleGeneral(Exception e) {
        activityLogService.logSystemError("UNHANDLED_ERROR", e.getMessage(), e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("message", "서버 오류가 발생했습니다"));
    }

    /**
     * com.vgc 코드가 의도적으로 던진 사용자 메시지(RuntimeException("한글 메시지") 등)만 노출한다.
     * 프레임워크/JDBC/NPE/ClassCast 등의 메시지는 내부 정보(SQL, 클래스명 등)를 담을 수 있어 일반 문구로 대체.
     */
    static boolean isUserFacingMessage(RuntimeException e) {
        String msg = e.getMessage();
        if (msg == null || msg.isBlank()) return false;
        Class<?> type = e.getClass();
        boolean allowedType = type.getName().startsWith("com.vgc.")
                || type == RuntimeException.class
                || type == IllegalArgumentException.class
                || type == IllegalStateException.class
                || type == UnsupportedOperationException.class;
        if (!allowedType) return false;
        StackTraceElement[] trace = e.getStackTrace();
        return trace.length > 0 && trace[0].getClassName().startsWith("com.vgc.");
    }
}
