package com.vgc.repository;

import com.vgc.entity.RequestStatus;
import com.vgc.entity.SnackRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface SnackRequestRepository extends JpaRepository<SnackRequest, Long> {
    Optional<SnackRequest> findByUserIdAndCatalogItemIdAndStatus(Long userId, Long catalogItemId, RequestStatus status);

    List<SnackRequest> findByCatalogItemIdAndStatus(Long catalogItemId, RequestStatus status);

    List<SnackRequest> findByUserIdOrderByCreatedAtDesc(Long userId);

    List<SnackRequest> findByUserIdAndStatus(Long userId, RequestStatus status);

    List<SnackRequest> findByUserIdAndStatusOrderByCreatedAtDesc(Long userId, RequestStatus status);

    List<SnackRequest> findTop20ByUserIdAndStatusNotOrderByCreatedAtDesc(Long userId, RequestStatus status);

    @Query("select r.catalogItem.id, coalesce(sum(r.quantity), 0) from SnackRequest r "
            + "where r.status = com.vgc.entity.RequestStatus.PENDING group by r.catalogItem.id")
    List<Object[]> sumPendingByItem();

    @Query("select coalesce(sum(r.quantity), 0) from SnackRequest r "
            + "where r.catalogItem.id = :catalogItemId and r.status = com.vgc.entity.RequestStatus.PENDING")
    long sumPendingQtyByCatalogItemId(@Param("catalogItemId") Long catalogItemId);

    @Query("select distinct r from SnackRequest r join fetch r.catalogItem join fetch r.user "
            + "where r.status = com.vgc.entity.RequestStatus.PENDING")
    List<SnackRequest> findPendingWithItemAndUser();

    @Query("select distinct r from SnackRequest r join fetch r.catalogItem join fetch r.user "
            + "where r.status in (com.vgc.entity.RequestStatus.PURCHASED, com.vgc.entity.RequestStatus.REJECTED) "
            + "order by coalesce(r.purchasedAt, r.rejectedAt, r.updatedAt) desc")
    List<SnackRequest> findProcessedWithItemAndUser();

    /** 관리자 처리 이력·내보내기용. 상태 목록 필터, 최신 처리 순. */
    @Query("select r from SnackRequest r join fetch r.catalogItem join fetch r.user left join fetch r.orderBatch "
            + "where r.status in :statuses "
            + "order by coalesce(r.purchasedAt, r.rejectedAt, r.updatedAt) desc, r.id desc")
    List<SnackRequest> findByStatusesWithDetails(@Param("statuses") Collection<RequestStatus> statuses,
                                                 Pageable pageable);

    @Query("select r from SnackRequest r join fetch r.catalogItem join fetch r.user left join fetch r.orderBatch "
            + "where r.id in :ids")
    List<SnackRequest> findAllWithDetailsByIdIn(@Param("ids") Collection<Long> ids);

    @Query("select r.orderBatch.id, count(r) from SnackRequest r "
            + "where r.orderBatch.id in :batchIds group by r.orderBatch.id")
    List<Object[]> countByOrderBatchIds(@Param("batchIds") Collection<Long> batchIds);

    /** 에이전트 개요용: 상태별 신청 건수. */
    long countByStatus(RequestStatus status);

    /** 에이전트 개요용: 상태별 신청에 포함된 서로 다른 품목 수. */
    @Query("select count(distinct r.catalogItem.id) from SnackRequest r where r.status = :status")
    long countDistinctCatalogItemIdByStatus(@Param("status") RequestStatus status);
}
