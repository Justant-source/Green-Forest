package com.vgc.repository;

import com.vgc.entity.AdminAuditLog;
import java.time.LocalDateTime;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AdminAuditLogRepository extends JpaRepository<AdminAuditLog, Long> {

    /** 조건은 모두 선택. from 포함, to 제외 (UTC 벽시계). 최신순. */
    @Query("""
            SELECT a FROM AdminAuditLog a
            WHERE (:actorType IS NULL OR a.actorType = :actorType)
              AND (:actorEmail IS NULL OR a.actorEmail = :actorEmail)
              AND (:from IS NULL OR a.createdAt >= :from)
              AND (:to IS NULL OR a.createdAt < :to)
            ORDER BY a.createdAt DESC, a.id DESC
            """)
    Page<AdminAuditLog> search(@Param("actorType") String actorType,
                               @Param("actorEmail") String actorEmail,
                               @Param("from") LocalDateTime from,
                               @Param("to") LocalDateTime to,
                               Pageable pageable);
}
