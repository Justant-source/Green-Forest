package com.vgc.config;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.vgc.service.AdminAuditService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

class AdminAuditInterceptorTest {

    private final AdminAuditService auditService = mock(AdminAuditService.class);
    private final AdminAuditInterceptor interceptor = new AdminAuditInterceptor(auditService);

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private void run(MockHttpServletRequest req, int status) {
        MockHttpServletResponse res = new MockHttpServletResponse();
        res.setStatus(status);
        interceptor.preHandle(req, res, null);
        interceptor.afterCompletion(req, res, null, null);
    }

    @Test
    void recordsAdminPostAsUser() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("admin@example.com", "N/A", java.util.List.of()));
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/admin/x");
        req.setQueryString("a=1");
        req.setRemoteAddr("10.0.0.5");

        run(req, 200);

        ArgumentCaptor<AdminAuditService.Entry> captor = ArgumentCaptor.forClass(AdminAuditService.Entry.class);
        verify(auditService).record(captor.capture());
        AdminAuditService.Entry e = captor.getValue();
        org.assertj.core.api.Assertions.assertThat(e.method()).isEqualTo("POST");
        org.assertj.core.api.Assertions.assertThat(e.path()).isEqualTo("/api/admin/x");
        org.assertj.core.api.Assertions.assertThat(e.query()).isEqualTo("a=1");
        org.assertj.core.api.Assertions.assertThat(e.actorEmail()).isEqualTo("admin@example.com");
        org.assertj.core.api.Assertions.assertThat(e.agentKeyId()).isNull();
        org.assertj.core.api.Assertions.assertThat(e.status()).isEqualTo(200);
        org.assertj.core.api.Assertions.assertThat(e.ip()).isEqualTo("10.0.0.5");
    }

    @Test
    void skipsAdminGetWithoutAgentAttribute() {
        run(new MockHttpServletRequest("GET", "/api/admin/x"), 200);
        verify(auditService, never()).record(any());
    }

    @Test
    void skipsNonAdminPathWithoutAgentAttribute() {
        run(new MockHttpServletRequest("POST", "/api/posts"), 200);
        verify(auditService, never()).record(any());
    }

    @Test
    void skipsAuditLogListItself() {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/admin/audit-logs");
        req.setAttribute("agentKeyId", 7L);
        run(req, 200);
        verify(auditService, never()).record(any());
    }

    @Test
    void recordsAgentGetAsAgent() {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/admin/requests");
        req.setAttribute("agentKeyId", 7L);
        req.setAttribute("agentKeyName", "reader-bot");

        run(req, 200);

        ArgumentCaptor<AdminAuditService.Entry> captor = ArgumentCaptor.forClass(AdminAuditService.Entry.class);
        verify(auditService).record(captor.capture());
        org.assertj.core.api.Assertions.assertThat(captor.getValue().agentKeyId()).isEqualTo(7L);
        org.assertj.core.api.Assertions.assertThat(captor.getValue().agentKeyName()).isEqualTo("reader-bot");
    }

    @Test
    void unhandledExceptionWithOkStatusIsRecordedAs500() {
        MockHttpServletRequest req = new MockHttpServletRequest("DELETE", "/api/admin/x");
        MockHttpServletResponse res = new MockHttpServletResponse();
        interceptor.afterCompletion(req, res, null, new IllegalStateException("boom"));

        ArgumentCaptor<AdminAuditService.Entry> captor = ArgumentCaptor.forClass(AdminAuditService.Entry.class);
        verify(auditService).record(captor.capture());
        org.assertj.core.api.Assertions.assertThat(captor.getValue().status()).isEqualTo(500);
    }

    @Test
    void auditServiceFailureDoesNotPropagate() {
        doThrow(new RuntimeException("db down")).when(auditService).record(any());
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/admin/x");
        assertThatCode(() -> run(req, 200)).doesNotThrowAnyException();
    }
}
