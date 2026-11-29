package com.vgc.service.timeroom;

import com.vgc.repository.event.EventRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 점령전 보드를 /topic/time-room/{eventId}/territory 로 push.
 * - 요청 스레드/커넥션을 잡지 않도록 별도 단일 스레드에서 실행한다(커밋 콜백 안에서 새 트랜잭션을 열면 커넥션 풀 교착).
 * - 150ms 안의 여러 요청은 1번의 push 로 합친다(26명이 동시에 눌러도 push 폭주 없음).
 * - 커밋 이후 최신 상태를 다시 읽어 보낸다. 공개 필드만(개인 정보 없음). 실패해도 점령 요청에는 영향 없음 —
 *   클라이언트는 5초 폴링으로 보완한다.
 */
@Component
public class TimeRoomTerritoryBroadcaster {
    private static final Logger log = LoggerFactory.getLogger(TimeRoomTerritoryBroadcaster.class);
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final SimpMessagingTemplate messaging;
    private final EventRepository eventRepository;
    private final TimeRoomTerritoryService territoryService;
    private final TransactionTemplate readTx;
    private final Set<Long> pending = ConcurrentHashMap.newKeySet();
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "time-room-territory-push");
        t.setDaemon(true);
        return t;
    });

    public TimeRoomTerritoryBroadcaster(SimpMessagingTemplate messaging, EventRepository eventRepository,
                                        @Lazy TimeRoomTerritoryService territoryService,
                                        PlatformTransactionManager txManager) {
        this.messaging = messaging;
        this.eventRepository = eventRepository;
        this.territoryService = territoryService;
        this.readTx = new TransactionTemplate(txManager);
        this.readTx.setReadOnly(true);
        this.readTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /** 커밋 이후 호출. 즉시 반환한다. */
    public void requestPublish(Long eventId) {
        if (pending.add(eventId)) {
            executor.schedule(() -> {
                pending.remove(eventId);
                publish(eventId);
            }, 150, TimeUnit.MILLISECONDS);
        }
    }

    void publish(Long eventId) {
        try {
            readTx.executeWithoutResult(status -> {
                var event = eventRepository.findById(eventId).orElse(null);
                if (event == null) return;
                LocalDateTime now = LocalDateTime.now(KST);
                List<TimeRoomTerritoryService.TimeRoomTerritoryBoardDto.CellInfo> cells =
                    territoryService.loadCells(eventId, now);
                var rk = territoryService.rankingSnapshot(event);
                messaging.convertAndSend("/topic/time-room/" + eventId + "/territory", Map.of(
                    "serverNowMs", now.atZone(KST).toInstant().toEpochMilli(),
                    "endAtMs", event.getEndAt().atZone(KST).toInstant().toEpochMilli(),
                    "cells", cells,
                    "rankingAsOfMs", rk.asOfMs,
                    "ranking", rk.entries));
            });
        } catch (Exception e) {
            log.warn("점령전 push 실패 eventId={}: {}", eventId, e.toString());
        }
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}
