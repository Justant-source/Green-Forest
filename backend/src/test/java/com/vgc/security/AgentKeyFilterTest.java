package com.vgc.security;

import com.vgc.entity.AgentApiKey;
import com.vgc.entity.User;
import com.vgc.service.AgentKeyService;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class AgentKeyFilterTest {

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    // ───────── isAllowed 허용 목록 ─────────

    @Test
    void getAdminReadsAreAllowed() {
        assertThat(AgentKeyFilter.isAllowed("GET", "/api/admin/users")).isTrue();
        assertThat(AgentKeyFilter.isAllowed("GET", "/api/admin/requests/snacks")).isTrue();
    }

    @Test
    void adminWritesOutsideRequestsAreBlocked() {
        assertThat(AgentKeyFilter.isAllowed("DELETE", "/api/admin/users/1")).isFalse();
        assertThat(AgentKeyFilter.isAllowed("POST", "/api/admin/drops/award")).isFalse();
        assertThat(AgentKeyFilter.isAllowed("PUT", "/api/admin/users/1")).isFalse();
    }

    @Test
    void requestProcessingIsAllowedForAllMethods() {
        assertThat(AgentKeyFilter.isAllowed("POST", "/api/admin/requests/catalog/sync")).isTrue();
        assertThat(AgentKeyFilter.isAllowed("POST", "/api/admin/requests/snacks/1/process")).isTrue();
        assertThat(AgentKeyFilter.isAllowed("PATCH", "/api/admin/requests/supplies/2")).isTrue();
    }

    @Test
    void agentKeyManagementIsBlockedEvenForGet() {
        assertThat(AgentKeyFilter.isAllowed("GET", "/api/admin/agent-keys")).isFalse();
        assertThat(AgentKeyFilter.isAllowed("POST", "/api/admin/agent-keys")).isFalse();
        assertThat(AgentKeyFilter.isAllowed("DELETE", "/api/admin/agent-keys/3")).isFalse();
    }

    @Test
    void agentApiDocsOnlyForGet() {
        assertThat(AgentKeyFilter.isAllowed("GET", "/v3/api-docs/agent")).isTrue();
        assertThat(AgentKeyFilter.isAllowed("POST", "/v3/api-docs/agent")).isFalse();
    }

    @Test
    void nonAdminPathsAreBlocked() {
        assertThat(AgentKeyFilter.isAllowed("GET", "/api/posts")).isFalse();
        assertThat(AgentKeyFilter.isAllowed("GET", "/api/bot/anything")).isFalse();
        assertThat(AgentKeyFilter.isAllowed("GET", "/v3/api-docs")).isFalse();
    }

    @Test
    void pathTraversalTricksAreBlocked() {
        assertThat(AgentKeyFilter.isAllowed("GET", "/api/admin/requests/../agent-keys")).isFalse();
        assertThat(AgentKeyFilter.isAllowed("GET", "/api/admin/../users/1")).isFalse();
        assertThat(AgentKeyFilter.isAllowed("GET", "/api//admin/users")).isFalse();
        assertThat(AgentKeyFilter.isAllowed("GET", "/api/admin/%2e%2e/users")).isFalse();
        assertThat(AgentKeyFilter.isAllowed("GET", "/api/admin/users;x=1")).isFalse();
        assertThat(AgentKeyFilter.isAllowed("GET", "/api/admin/users\\x")).isFalse();
        assertThat(AgentKeyFilter.isAllowed(null, "/api/admin/users")).isFalse();
    }

    // ───────── 필터 동작 ─────────

    private static AgentApiKey key(long id, String name, String email) {
        User u = new User();
        u.setEmail(email);
        u.setRole("ADMIN");
        AgentApiKey k = new AgentApiKey();
        k.setId(id);
        k.setName(name);
        k.setUser(u);
        return k;
    }

    @Test
    void missingHeaderPassesThroughUntouched() throws Exception {
        AgentKeyService service = mock(AgentKeyService.class);
        AgentKeyFilter filter = new AgentKeyFilter(service);
        MockHttpServletRequest req = new MockHttpServletRequest("DELETE", "/api/admin/users/1");
        MockHttpServletResponse res = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(req, res, chain);

        verify(chain).doFilter(req, res);
        verifyNoInteractions(service);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(req.getAttribute(AgentKeyFilter.ATTR_KEY_ID)).isNull();
    }

    @Test
    void badKeyGets401AndStopsChain() throws Exception {
        AgentKeyService service = mock(AgentKeyService.class);
        when(service.authenticate(anyString())).thenReturn(Optional.empty());
        AgentKeyFilter filter = new AgentKeyFilter(service);
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/admin/users");
        req.addHeader("X-Agent-Key", "gfa_wrong");
        MockHttpServletResponse res = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(req, res, chain);

        assertThat(res.getStatus()).isEqualTo(401);
        assertThat(res.getContentAsString()).isEqualTo("{\"error\":\"Unauthorized\"}");
        verifyNoInteractions(chain);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void validKeyOnAllowedPathSetsAgentAuthorityAndAttributes() throws Exception {
        AgentKeyService service = mock(AgentKeyService.class);
        when(service.authenticate(anyString())).thenReturn(Optional.of(key(7L, "pickle", "pickle-agent")));
        AgentKeyFilter filter = new AgentKeyFilter(service);
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/admin/requests/catalog/sync");
        req.addHeader("X-Agent-Key", "gfa_valid");
        MockHttpServletResponse res = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(req, res, chain);

        verify(chain).doFilter(req, res);
        assertThat(req.getAttribute("agentKeyId")).isEqualTo(7L);
        assertThat(req.getAttribute("agentKeyName")).isEqualTo("pickle");
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertThat(auth.getName()).isEqualTo("pickle-agent");
        assertThat(auth.getAuthorities().stream().map(g -> g.getAuthority()).toList())
                .containsExactlyInAnyOrder("ROLE_ADMIN", "ROLE_AGENT");
        assertThat(auth.isAuthenticated()).isTrue();
    }

    @Test
    void validKeyOnForbiddenPathGets403AndStopsChain() throws Exception {
        AgentKeyService service = mock(AgentKeyService.class);
        when(service.authenticate(anyString())).thenReturn(Optional.of(key(7L, "pickle", "pickle-agent")));
        AgentKeyFilter filter = new AgentKeyFilter(service);
        MockHttpServletRequest req = new MockHttpServletRequest("DELETE", "/api/admin/users/1");
        req.addHeader("X-Agent-Key", "gfa_valid");
        MockHttpServletResponse res = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(req, res, chain);

        assertThat(res.getStatus()).isEqualTo(403);
        assertThat(res.getContentAsString()).isEqualTo("{\"error\":\"Forbidden\"}");
        verifyNoInteractions(chain);
    }
}
