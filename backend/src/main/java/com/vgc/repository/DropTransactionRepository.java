package com.vgc.repository;

import com.vgc.entity.DropTransaction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.vgc.entity.DropReasonType;
import java.time.LocalDateTime;
import java.util.List;

public interface DropTransactionRepository extends JpaRepository<DropTransaction, Long> {

    Page<DropTransaction> findByUserIdOrderByCreatedAtDesc(Long userId, Pageable pageable);

    @Query("SELECT COALESCE(SUM(d.amount), 0) FROM DropTransaction d WHERE d.user.id = :userId")
    int sumAmountByUserId(@Param("userId") Long userId);

    @Query("SELECT COALESCE(SUM(d.amount), 0) FROM DropTransaction d " +
           "WHERE d.user.id = :userId AND d.createdAt >= :startDate AND d.createdAt < :endDate")
    int sumAmountByUserIdAndPeriod(@Param("userId") Long userId,
                                   @Param("startDate") LocalDateTime startDate,
                                   @Param("endDate") LocalDateTime endDate);

    @Query("SELECT d.user.id, COALESCE(SUM(d.amount), 0) FROM DropTransaction d " +
           "WHERE d.createdAt >= :startDate AND d.createdAt < :endDate " +
           "GROUP BY d.user.id")
    List<Object[]> sumAmountGroupByUserForPeriod(@Param("startDate") LocalDateTime startDate,
                                                 @Param("endDate") LocalDateTime endDate);

    @Query("SELECT d.user.id, COALESCE(SUM(d.amount), 0) FROM DropTransaction d " +
           "WHERE d.createdAt >= :startDate AND d.createdAt < :endDate AND d.amount > 0 " +
           "GROUP BY d.user.id")
    List<Object[]> sumPositiveAmountGroupByUserForPeriod(@Param("startDate") LocalDateTime startDate,
                                                         @Param("endDate") LocalDateTime endDate);

    @Query("SELECT COUNT(d) FROM DropTransaction d " +
           "WHERE d.createdAt >= :startDate AND d.createdAt < :endDate")
    long countByPeriod(@Param("startDate") LocalDateTime startDate,
                       @Param("endDate") LocalDateTime endDate);

    @Query("SELECT COALESCE(SUM(d.amount), 0) FROM DropTransaction d " +
           "WHERE d.createdAt >= :startDate AND d.createdAt < :endDate AND d.amount > 0")
    int sumPositiveAmountByPeriod(@Param("startDate") LocalDateTime startDate,
                                  @Param("endDate") LocalDateTime endDate);

    boolean existsByUserIdAndReasonTypeAndRelatedPostId(Long userId, DropReasonType reasonType, Long relatedPostId);

    int countByUserIdAndReasonTypeAndRelatedPostId(Long userId, DropReasonType reasonType, Long relatedPostId);

    /**
     * 잠금 읽기(FOR UPDATE)로 최신 커밋 기준 중복 확인. REPEATABLE READ 의 오래된 스냅샷을 피한다.
     * 반드시 사용자 행 잠금(UserRepository.lockRowById) 뒤, 트랜잭션 안에서 호출.
     */
    @Query(value = "SELECT id FROM drop_transactions WHERE user_id = :userId AND reason_type = :reason " +
                   "AND related_post_id = :postId FOR UPDATE", nativeQuery = true)
    List<Long> lockIdsByUserAndReasonAndPost(@Param("userId") Long userId,
                                             @Param("reason") String reason,
                                             @Param("postId") Long postId);

    List<DropTransaction> findByUserIdAndReasonTypeAndRelatedPostId(Long userId, DropReasonType reasonType, Long relatedPostId);

    java.util.Optional<DropTransaction> findFirstByReasonTypeAndRelatedPostIdAndAmountGreaterThanOrderByCreatedAtAsc(
            DropReasonType reasonType, Long relatedPostId, int amount);

    // ── 관리자 이력 조회 (필터/페이징) ──
    @Query(value = "SELECT d FROM DropTransaction d JOIN FETCH d.user ORDER BY d.createdAt DESC",
           countQuery = "SELECT COUNT(d) FROM DropTransaction d")
    Page<DropTransaction> findAllForAdmin(Pageable pageable);

    @Query(value = "SELECT d FROM DropTransaction d JOIN FETCH d.user WHERE d.reasonType IN :types ORDER BY d.createdAt DESC",
           countQuery = "SELECT COUNT(d) FROM DropTransaction d WHERE d.reasonType IN :types")
    Page<DropTransaction> findByReasonTypesForAdmin(@Param("types") List<DropReasonType> types, Pageable pageable);
}
