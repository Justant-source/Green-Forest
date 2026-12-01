package com.vgc.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.vgc.repository.UserRepository;
import com.vgc.util.AppTime;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Date;
import java.util.List;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtUtil jwtUtil;
    private final UserRepository userRepository;

    public JwtAuthenticationFilter(JwtUtil jwtUtil, UserRepository userRepository) {
        this.jwtUtil = jwtUtil;
        this.userRepository = userRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");

        if (header != null && header.startsWith("Bearer ")) {
            String token = header.substring(7);
            if (jwtUtil.validateToken(token)) {
                String email = jwtUtil.extractEmail(token);
                userRepository.findByEmail(email).ifPresent(user -> {
                    Date issuedAt = jwtUtil.extractIssuedAt(token);
                    Instant tokenIssuedAt = issuedAt.toInstant();
                    LocalDateTime passwordChangedAt = user.getPasswordChangedAt();
                    // password_changed_at 은 UTC 벽시계
                    Instant passwordChangedInstant = passwordChangedAt == null
                            ? null
                            : passwordChangedAt.toInstant(java.time.ZoneOffset.UTC);
                    if (passwordChangedInstant == null || tokenIssuedAt.isAfter(passwordChangedInstant)) {
                        UsernamePasswordAuthenticationToken auth =
                                new UsernamePasswordAuthenticationToken(email, null,
                                        // users.role 은 요청마다 DB에서 읽으므로 권한 변경이 즉시 반영된다
                                        "ADMIN".equals(user.getRole())
                                                ? List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))
                                                : Collections.emptyList());
                        SecurityContextHolder.getContext().setAuthentication(auth);
                    }
                });
            }
        }

        filterChain.doFilter(request, response);
    }
}
