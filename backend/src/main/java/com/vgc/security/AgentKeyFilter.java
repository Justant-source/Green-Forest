package com.vgc.security;

import com.vgc.entity.AgentApiKey;
import com.vgc.service.AgentKeyService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;

/**
 * AI 에이전트 키({@code X-Agent-Key}) 인증 필터.
 *
 * <p>헤더가 있을 때만 동작한다. 키가 유효하면 키 소유 계정(ADMIN)으로 인증하되 권한을
 * ROLE_ADMIN + ROLE_AGENT 로 표시하고, {@link #isAllowed} 허용 목록 밖의 요청은 403 으로 막는다.
 * 이 필터는 JwtAuthenticationFilter 뒤에 등록해야 한다(뒤에서 Authentication 이 덮여 허용 목록이 우회되는 것을 막음).
 */
@Component
public class AgentKeyFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Agent-Key";
    /** 요청 속성 이름. 감사 로그 인터셉터가 읽으므로 변경 금지. */
    public static final String ATTR_KEY_ID = "agentKeyId";
    /** 요청 속성 이름. 감사 로그 인터셉터가 읽으므로 변경 금지. */
    public static final String ATTR_KEY_NAME = "agentKeyName";

    private final AgentKeyService agentKeyService;

    public AgentKeyFilter(AgentKeyService agentKeyService) {
        this.agentKeyService = agentKeyService;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getHeader(HEADER) == null;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {

        Optional<AgentApiKey> authenticated = agentKeyService.authenticate(req.getHeader(HEADER));
        if (authenticated.isEmpty()) {
            writeJson(res, HttpServletResponse.SC_UNAUTHORIZED, "{\"error\":\"Unauthorized\"}");
            return;
        }
        AgentApiKey key = authenticated.get();

        if (!isAllowed(req.getMethod(), req.getRequestURI())) {
            writeJson(res, HttpServletResponse.SC_FORBIDDEN, "{\"error\":\"Forbidden\"}");
            return;
        }

        req.setAttribute(ATTR_KEY_ID, key.getId());
        req.setAttribute(ATTR_KEY_NAME, key.getName());
        // 3인자 생성자는 authenticated=true 를 설정한다 (AnonymousAuthenticationToken 을 쓰면 .authenticated() 매처가 실패)
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        key.getUser().getEmail(),
                        "N/A",
                        AuthorityUtils.createAuthorityList("ROLE_ADMIN", "ROLE_AGENT")));
        chain.doFilter(req, res);
    }

    /**
     * 에이전트 허용 목록. 이 메서드가 정책의 단일 출처다.
     * <ul>
     *   <li>GET /api/admin/** (단, /api/admin/agent-keys 제외) — 조회</li>
     *   <li>/api/admin/requests/** (모든 메서드) — 간식·물품 신청 처리, 카탈로그 동기화, 재고 확인</li>
     *   <li>GET /v3/api-docs/agent — 에이전트용 API 문서</li>
     * </ul>
     * 경로 우회 시도(".." , "//", 퍼센트 인코딩, ";", "\\")는 전부 거부한다.
     */
    static boolean isAllowed(String method, String path) {
        if (method == null || path == null) {
            return false;
        }
        if (path.contains("..") || path.contains("//") || path.contains("%")
                || path.contains(";") || path.contains("\\")) {
            return false;
        }
        boolean get = "GET".equalsIgnoreCase(method);
        if (get && "/v3/api-docs/agent".equals(path)) {
            return true;
        }
        if (path.startsWith("/api/admin/agent-keys")) {
            return false;
        }
        if (get && path.startsWith("/api/admin/")) {
            return true;
        }
        return path.startsWith("/api/admin/requests/");
    }

    private static void writeJson(HttpServletResponse res, int status, String body) throws IOException {
        res.setStatus(status);
        res.setContentType("application/json");
        res.setCharacterEncoding("UTF-8");
        res.getWriter().write(body);
    }
}
