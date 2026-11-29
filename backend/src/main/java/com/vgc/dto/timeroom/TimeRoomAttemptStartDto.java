package com.vgc.dto.timeroom;

import java.time.LocalDateTime;
import java.util.Map;

public class TimeRoomAttemptStartDto {
    public Long attemptId;
    public String questKey;
    public int attemptNo;
    public int cost;
    public int myDrops;
    public LocalDateTime startedAt;
    public Map<String, Object> payload;

    public TimeRoomAttemptStartDto(Long attemptId, String questKey, int attemptNo, int cost,
                                   int myDrops, LocalDateTime startedAt, Map<String, Object> payload) {
        this.attemptId = attemptId;
        this.questKey = questKey;
        this.attemptNo = attemptNo;
        this.cost = cost;
        this.myDrops = myDrops;
        this.startedAt = startedAt;
        this.payload = payload;
    }
}
