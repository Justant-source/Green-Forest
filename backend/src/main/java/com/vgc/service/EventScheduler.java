package com.vgc.service;

import com.vgc.util.AppTime;
import com.vgc.service.event.EventService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Component
public class EventScheduler {

    private final EventService eventService;

    public EventScheduler(EventService eventService) {
        this.eventService = eventService;
    }

    @Scheduled(cron = "0 * * * * *", zone = "Asia/Seoul")
    public void transitionStatuses() {
        LocalDateTime now = AppTime.nowUtc();
        eventService.activateDueEvents(now);
        eventService.endDueEvents(now);
    }
}
