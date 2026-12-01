package com.vgc.service.timeroom;

import com.vgc.repository.timeroom.TimeRoomCellRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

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

    /** 보드가 이미 있다고 확인된 이벤트. 이후 호출은 락·DB 조회 없이 바로 반환한다(2초 폴링 직렬화 방지). */
    private final Set<Long> ready = ConcurrentHashMap.newKeySet();
    private final Object initLock = new Object();
    private static final int MAX_READY = 10_000;

    /** 이미 초기화 확인된 이벤트인지(락 없음). */
    public boolean isReady(Long eventId) {
        return ready.contains(eventId);
    }

    public void ensure(Long eventId) {
        if (ready.contains(eventId)) return; // 빠른 경로: 락 없음
        synchronized (initLock) { // 최초 초기화 때만 직렬화
            if (ready.contains(eventId)) return;
            if (cellRepository.countByEventId(eventId) < TimeRoomTerritoryService.BOARD_SIZE) {
                tx.executeWithoutResult(s -> {
                    for (int i = 0; i < TimeRoomTerritoryService.BOARD_SIZE; i++) cellRepository.insertIgnore(eventId, i);
                });
            }
            if (ready.size() >= MAX_READY) ready.clear(); // 상한: 비워도 다음 호출이 다시 확인하므로 안전
            ready.add(eventId);
        }
    }
}
