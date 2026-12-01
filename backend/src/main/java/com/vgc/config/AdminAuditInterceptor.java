package com.vgc.config;

import com.vgc.security.ClientIp;
import com.vgc.service.AdminAuditService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 관리자 쓰기 요청과 에이전트 요청을 감사 로그에 남긴다.
 * 기록 대상: (/api/admin/** 이고 GET 이 아님) 또는 agentKeyId 속성이 있는 요청.
 * 요청 본문·헤더는 기록하지 않는다. 기록 실패는 응답에 영향을 주지 않는다.
 */
@Component
public class AdminAuditInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(AdminAuditInterceptor.class);

    /** 에이전트 인증 필터가 요청 속성에 넣는 값 (Long). */
    static final String ATTR_AGENT_KEY_ID = "agentKeyId";
    /** 에이전트 인증 필터가 요청 속성에 넣는 값 (String). */
    static final String ATTR_AGENT_KEY_NAME = "agentKeyName";

    private static final String ATTR_START_NANOS = AdminAuditInterceptor.class.getName() + ".startNanos";
    private static final String ADMIN_PREFIX = "/api/admin/";
    /** 감사 로그 조회 자체는 기록하지 않는다 (노이즈 방지). */
    private static final String AUDIT_LIST_PATH = "/api/admin/audit-logs";

    private final AdminAuditService auditService;

    public AdminAuditInterceptor(AdminAuditService auditService) {
        this.auditService = auditService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        request.setAttribute(ATTR_START_NANOS, System.nanoTime());
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        try {
            String method = request.getMethod();
            String path = request.getRequestURI();
            Long agentKeyId = agentKeyIdOf(request);
            boolean agent = agentKeyId != null;

            if (!agent && !path.startsWith(ADMIN_PREFIX)) return;
            if (!agent && "GET".equalsIgnoreCase(method)) return;
            if ("GET".equalsIgnoreCase(method) && AUDIT_LIST_PATH.equals(path)) return;

            int status = response.getStatus();
            if (ex != null && status < 400) status = 500; // 처리되지 않은 예외는 200 으로 남는 경우가 있어 보정

            Object agentName = request.getAttribute(ATTR_AGENT_KEY_NAME);
            auditService.record(new AdminAuditService.Entry(
                    currentActorEmail(),
                    agentKeyId,
                    agentName instanceof String s ? s : null,
                    method,
                    path,
                    request.getQueryString(),
                    status,
                    durationMs(request),
                    ClientIp.of(request)));
        } catch (RuntimeException e) {
            log.warn("[ADMIN_AUDIT] 감사 로그 처리 실패 error={}", e.toString());
        }
    }

    private static Long agentKeyIdOf(HttpServletRequest request) {
        Object v = request.getAttribute(ATTR_AGENT_KEY_ID);
        return v instanceof Long l ? l : null;
    }

    private static int durationMs(HttpServletRequest request) {
        Object start = request.getAttribute(ATTR_START_NANOS);
        if (!(start instanceof Long startNanos)) return 0;
        long ms = (System.nanoTime() - startNanos) / 1_000_000L;
        return (int) Math.min(ms, Integer.MAX_VALUE);
    }

    private static String currentActorEmail() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) return null;
        return auth.getName();
    }
}
