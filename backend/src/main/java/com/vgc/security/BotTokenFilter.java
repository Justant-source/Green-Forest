package com.vgc.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Component
public class BotTokenFilter extends OncePerRequestFilter {

    // 기본값 없음(빈 문자열) — 미설정 시 모든 /api/bot/** 요청을 401로 거부(fail-closed)
    @Value("${bot.token:}")
    private String botToken;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        if (path.startsWith("/api/bot/")) {
            String token = request.getHeader("X-Bot-Token");
            if (!isValid(token)) {
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                response.getWriter().write("{\"error\":\"Unauthorized\"}");
                return;
            }
        }
        filterChain.doFilter(request, response);
    }

    private boolean isValid(String presented) {
        if (botToken == null || botToken.isBlank() || presented == null) {
            return false;
        }
        // timing-safe 비교
        return MessageDigest.isEqual(
                presented.getBytes(StandardCharsets.UTF_8),
                botToken.getBytes(StandardCharsets.UTF_8));
    }
}
