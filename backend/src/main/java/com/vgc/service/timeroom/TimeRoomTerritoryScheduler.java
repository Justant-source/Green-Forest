package com.vgc.service.timeroom;

import com.vgc.entity.event.Event;
import com.vgc.repository.event.EventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * 점령전 점수 동기화. 15초마다 진행 중(또는 종료 후 10분 이내) TIME_ROOM 이벤트의 TERRITORY 점수를 다시 계산한다.
 * 이벤트별 별도 트랜잭션(syncScores = REQUIRES_NEW)이라 한 이벤트의 실패가 다른 이벤트에 영향을 주지 않는다.
 */
@Component
public class TimeRoomTerritoryScheduler {
    private static final Logger log = LoggerFactory.getLogger(TimeRoomTerritoryScheduler.class);

    private final EventRepository eventRepository;
    private final TimeRoomTerritoryService territoryService;
    private final TimeRoomBoardInitializer boardInitializer;

    public TimeRoomTerritoryScheduler(EventRepository eventRepository, TimeRoomTerritoryService territoryService,
                                      TimeRoomBoardInitializer boardInitializer) {
        this.boardInitializer = boardInitializer;
        this.eventRepository = eventRepository;
        this.territoryService = territoryService;
    }

    @Scheduled(fixedDelay = 15000, initialDelay = 20000)
    public void syncTerritoryScores() {
        LocalDateTime since = LocalDateTime.now(ZoneId.of("Asia/Seoul")).minusMinutes(10);
        try {
            for (Event e : eventRepository.findTimeRoomEventsForTerritorySync(since)) {
                try {
                    boardInitializer.ensure(e.getId());
                    territoryService.syncScores(e.getId());
                } catch (Exception ex) {
                    log.error("TERRITORY 점수 동기화 실패 eventId={}", e.getId(), ex);
                }
            }
        } catch (Exception ex) {
            log.error("TERRITORY 스케줄러 오류", ex);
        }
    }
}
