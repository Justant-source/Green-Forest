package com.vgc.repository;

import com.vgc.entity.SnackOrderBatch;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface SnackOrderBatchRepository extends JpaRepository<SnackOrderBatch, Long> {

    @Query("select b.id from SnackOrderBatch b order by b.createdAt desc, b.id desc")
    List<Long> findRecentIds(Pageable pageable);

    @Query("select distinct b from SnackOrderBatch b left join fetch b.items i left join fetch i.catalogItem "
            + "left join fetch b.createdBy where b.id in :ids")
    List<SnackOrderBatch> findWithItemsByIdIn(@Param("ids") Collection<Long> ids);
}
