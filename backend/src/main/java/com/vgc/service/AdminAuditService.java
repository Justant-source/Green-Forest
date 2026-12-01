package com.vgc.service;

import com.vgc.entity.AdminAuditLog;
import com.vgc.repository.AdminAuditLogRepository;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** 관리자 감사 로그 기록·조회. record 는 어떤 경우에도 예외를 던지지 않는다. */
@Service
public class AdminAuditService {

    private static final Logger log = LoggerFactory.getLogger(AdminAuditService.class);

    public static final String ACTOR_USER = "USER";
    public static final String ACTOR_AGENT = "AGENT";

    private final AdminAuditLogRepository repository;
    private final TransactionTemplate requiresNewTx;

    public AdminAuditService(AdminAuditLogRepository repository, PlatformTransactionManager txManager) {
        this.repository = repository;
        this.requiresNewTx = new TransactionTemplate(txManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** 기록 한 건의 입력값. 요청 본문·헤더는 포함하지 않는다. */
    public record Entry(String actorEmail, Long agentKeyId, String agentKeyName,
                        String method, String path, String query,
                        int status, int durationMs, String ip) {}

    /**
     * 별도 트랜잭션(REQUIRES_NEW)으로 저장한다. 실패해도 호출자 요청에 영향을 주지 않도록 예외는 로그만 남긴다.
     */
    public void record(Entry entry) {
        try {
            AdminAuditLog row = new AdminAuditLog(
                    truncate(entry.actorEmail(), 255),
                    entry.agentKeyId() != null ? ACTOR_AGENT : ACTOR_USER,
                    entry.agentKeyId(),
                    truncate(entry.agentKeyName(), 100),
                    truncate(entry.method(), 10),
                    truncate(entry.path(), 500),
                    truncate(entry.query(), 1000),
                    entry.status(),
                    Math.max(0, entry.durationMs()),
                    truncate(entry.ip(), 64));
            requiresNewTx.executeWithoutResult(status -> repository.save(row));
        } catch (RuntimeException e) {
            log.warn("[ADMIN_AUDIT] 감사 로그 저장 실패 method={} path={} error={}",
                    entry == null ? null : entry.method(),
                    entry == null ? null : entry.path(),
                    e.toString());
        }
    }

    /** 조건 검색. size 는 1~200 으로 제한, 최신순. actorType 은 USER | AGENT | null. */
    @Transactional(readOnly = true)
    public Page<AdminAuditLog> search(String actorType, String actorEmail,
                                      LocalDateTime from, LocalDateTime to, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 200);
        int safePage = Math.max(page, 0);
        return repository.search(blankToNull(actorType), blankToNull(actorEmail), from, to,
                PageRequest.of(safePage, safeSize, Sort.unsorted()));
    }

    private static String truncate(String v, int max) {
        if (v == null) return null;
        return v.length() <= max ? v : v.substring(0, max);
    }

    private static String blankToNull(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }
}
