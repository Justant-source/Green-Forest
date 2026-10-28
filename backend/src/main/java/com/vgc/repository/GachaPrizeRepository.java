package com.vgc.repository;

import com.vgc.entity.GachaPrize;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface GachaPrizeRepository extends JpaRepository<GachaPrize, Long> {
    List<GachaPrize> findByActiveTrueAndRemainingStockGreaterThanOrderByDisplayOrderAscIdAsc(int minStock);

    // 일반 상품은 재고>0 만, 보장(선물) 상품은 품절이어도 노출 (프론트에서 disable 표시)
    @Query("SELECT p FROM GachaPrize p WHERE p.active = true AND (p.remainingStock > 0 OR p.guaranteed = true) ORDER BY p.displayOrder ASC, p.id ASC")
    List<GachaPrize> findListablePrizes();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM GachaPrize p WHERE p.id = :id")
    Optional<GachaPrize> findForUpdateById(@Param("id") Long id);
}
