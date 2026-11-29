package com.vgc.dto.timeroom;

import java.time.LocalDateTime;

public class TimeRoomMyRankDto {
    public String questKey;
    public int rank;
    public int total;
    public int score;
    public int cost;
    public int myDrops;
    public LocalDateTime viewedAt;

    public TimeRoomMyRankDto(String questKey, int rank, int total, int score, int cost, int myDrops, LocalDateTime viewedAt) {
        this.questKey = questKey;
        this.rank = rank;
        this.total = total;
        this.score = score;
        this.cost = cost;
        this.myDrops = myDrops;
        this.viewedAt = viewedAt;
    }
}
