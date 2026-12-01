package com.vgc.repository;

import com.vgc.entity.CatalogSyncRun;
import com.vgc.entity.CatalogSyncStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface CatalogSyncRunRepository extends JpaRepository<CatalogSyncRun, Long> {
    Optional<CatalogSyncRun> findFirstByStatusOrderByStartedAtDesc(CatalogSyncStatus status);

    Optional<CatalogSyncRun> findFirstByStatusOrderByFinishedAtDesc(CatalogSyncStatus status);

    boolean existsByStatus(CatalogSyncStatus status);

    /** 에이전트 개요용: 상태와 무관한 가장 최근 동기화 실행. */
    Optional<CatalogSyncRun> findFirstByOrderByStartedAtDesc();
}
