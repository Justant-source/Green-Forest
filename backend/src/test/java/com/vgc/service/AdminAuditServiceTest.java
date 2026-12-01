package com.vgc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

import com.vgc.entity.AdminAuditLog;
import com.vgc.repository.AdminAuditLogRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

class AdminAuditServiceTest {

    private final AdminAuditLogRepository repository = mock(AdminAuditLogRepository.class);
    private final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
    private final AdminAuditService service = new AdminAuditService(repository, txManager);

    @Test
    void recordTruncatesAndDerivesAgentActorType() {
        String longPath = "/api/admin/" + "p".repeat(600);
        service.record(new AdminAuditService.Entry("a@x.com", 3L, "bot", "POST", longPath, null, 201, 12, "1.2.3.4"));

        ArgumentCaptor<AdminAuditLog> captor = ArgumentCaptor.forClass(AdminAuditLog.class);
        verify(repository).save(captor.capture());
        AdminAuditLog row = captor.getValue();
        assertThat(row.getActorType()).isEqualTo("AGENT");
        assertThat(row.getPath()).hasSize(500);
        assertThat(row.getAgentKeyId()).isEqualTo(3L);
    }

    @Test
    void recordUserActorWhenNoAgentKey() {
        service.record(new AdminAuditService.Entry("a@x.com", null, null, "PUT", "/api/admin/y", "q=1", 200, 5, null));

        ArgumentCaptor<AdminAuditLog> captor = ArgumentCaptor.forClass(AdminAuditLog.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().getActorType()).isEqualTo("USER");
    }

    @Test
    void recordNeverThrowsWhenSaveFails() {
        doThrow(new RuntimeException("db down")).when(repository).save(any());
        assertThatCode(() -> service.record(
                new AdminAuditService.Entry(null, null, null, "POST", "/api/admin/z", null, 500, 1, null)))
                .doesNotThrowAnyException();
    }
}
