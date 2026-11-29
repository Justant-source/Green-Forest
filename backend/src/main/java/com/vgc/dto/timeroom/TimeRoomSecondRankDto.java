package com.vgc.dto.timeroom;

import java.time.LocalDateTime;

public class TimeRoomSecondRankDto {
    public String questKey;
    public Integer score;
    public int cost;
    public int myDrops;
    public LocalDateTime viewedAt;

    public TimeRoomSecondRankDto(String questKey, Integer score, int cost, int myDrops, LocalDateTime viewedAt) {
        this.questKey = questKey;
        this.score = score;
        this.cost = cost;
        this.myDrops = myDrops;
        this.viewedAt = viewedAt;
    }
}
