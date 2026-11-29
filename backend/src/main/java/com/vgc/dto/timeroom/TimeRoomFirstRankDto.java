package com.vgc.dto.timeroom;

import java.time.LocalDateTime;

public class TimeRoomFirstRankDto {
    public String questKey;
    public Integer score;  // null if no participants
    public int cost;
    public int myDrops;
    public LocalDateTime viewedAt;

    public TimeRoomFirstRankDto(String questKey, Integer score, int cost, int myDrops, LocalDateTime viewedAt) {
        this.questKey = questKey;
        this.score = score;
        this.cost = cost;
        this.myDrops = myDrops;
        this.viewedAt = viewedAt;
    }
}
