package com.vgc.service.timeroom;

import com.vgc.repository.timeroom.TimeRoomCellRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 점령전 보드(25칸) 멱등 생성. 요청 트랜잭션 밖에서(컨트롤러/스케줄러가) 호출한다.
 * 동시에 첫 요청이 몰려도 JVM 락으로 직렬화하고 INSERT IGNORE 로 중복을 무시해, 칸 행 삽입 경합으로 인한 교착을 막는다.
 */
@Component
public class TimeRoomBoardInitializer {
    private final TimeRoomCellRepository cellRepository;
    private final TransactionTemplate tx;

    public TimeRoomBoardInitializer(TimeRoomCellRepository cellRepository, PlatformTransactionManager txManager) {
        this.cellRepository = cellRepository;
        this.tx = new TransactionTemplate(txManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public synchronized void ensure(Long eventId) {
        if (cellRepository.countByEventId(eventId) >= TimeRoomTerritoryService.BOARD_SIZE) return;
        tx.executeWithoutResult(s -> {
            for (int i = 0; i < TimeRoomTerritoryService.BOARD_SIZE; i++) cellRepository.insertIgnore(eventId, i);
        });
    }
}
