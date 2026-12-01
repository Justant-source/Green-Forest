package com.vgc.service;

import com.vgc.util.KoreanHolidays;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

@Component
public class AttendanceScheduler {

    private final AttendanceDrawCoordinator coordinator;

    public AttendanceScheduler(AttendanceDrawCoordinator coordinator) {
        this.coordinator = coordinator;
    }

    @Scheduled(cron = "0 0 11 * * MON-FRI", zone = "Asia/Seoul")
    public void drawDailyWinner() {
        LocalDate today = com.vgc.util.AppTime.todayKst();
        if (KoreanHolidays.isHoliday(today)) {
            return;
        }
        coordinator.draw(today);
    }
}
