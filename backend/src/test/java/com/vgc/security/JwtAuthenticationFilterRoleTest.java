package com.vgc.security;

import com.vgc.entity.User;
import com.vgc.repository.UserRepository;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** /api/admin/** 는 hasRole("ADMIN") 이므로, 필터가 role=ADMIN 에게만 ROLE_ADMIN 을 부여하는지 검증. */
class JwtAuthenticationFilterRoleTest {

    private static final String SECRET = "test-secret-test-secret-test-secret-test-secret";

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private Authentication authFor(String role) throws Exception {
        JwtUtil jwtUtil = new JwtUtil(SECRET);
        UserRepository repo = mock(UserRepository.class);
        User u = new User();
        u.setEmail("u1");
        u.setRole(role);
        when(repo.findByEmail("u1")).thenReturn(Optional.of(u));
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(jwtUtil, repo);
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/admin/gacha/prizes");
        req.addHeader("Authorization", "Bearer " + jwtUtil.generateToken("u1"));
        filter.doFilter(req, new MockHttpServletResponse(), mock(FilterChain.class));
        return SecurityContextHolder.getContext().getAuthentication();
    }

    @Test
    void adminGetsRoleAdmin() throws Exception {
        Authentication a = authFor("ADMIN");
        assertNotNull(a);
        assertTrue(a.getAuthorities().stream().anyMatch(g -> "ROLE_ADMIN".equals(g.getAuthority())));
    }

    @Test
    void normalUserHasNoRoleAdmin() throws Exception {
        Authentication a = authFor("USER");
        assertNotNull(a);
        assertTrue(a.getAuthorities().isEmpty());
    }
}
