package com.vgc.security;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 클라이언트 IP 추출.
 * 신뢰 가정: 운영은 Cloudflare → nginx → backend. 백엔드 포트는 외부에 직접 노출되지 않는다고 가정하고
 * 1) CF-Connecting-IP (Cloudflare 가 설정, 클라이언트가 보낸 값은 덮어씀)
 * 2) X-Real-IP (nginx 가 설정)
 * 3) X-Forwarded-For 의 "마지막" 값 (가장 가까운 프록시가 덧붙인 값; 첫 값은 클라이언트가 위조 가능)
 * 4) remoteAddr 순으로 사용한다. 백엔드가 직접 노출되면 위 헤더는 위조될 수 있다.
 */
public final class ClientIp {

    private ClientIp() {}

    public static String of(HttpServletRequest request) {
        String cf = clean(request.getHeader("CF-Connecting-IP"));
        if (cf != null) return cf;
        String real = clean(request.getHeader("X-Real-IP"));
        if (real != null) return real;
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            String[] parts = xff.split(",");
            String last = clean(parts[parts.length - 1]);
            if (last != null) return last;
        }
        return request.getRemoteAddr();
    }

    private static String clean(String v) {
        if (v == null) return null;
        String t = v.trim();
        return t.isEmpty() || t.length() > 64 ? null : t;
    }
}
