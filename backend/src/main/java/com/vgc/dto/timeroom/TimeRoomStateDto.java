package com.vgc.dto.timeroom;

import java.time.LocalDateTime;
import java.util.List;

public class TimeRoomStateDto {
    public Long eventId;
    public String status;
    public LocalDateTime startAt;
    public LocalDateTime endAt;
    public LocalDateTime serverNow;
    public int myDrops;
    public TimeRoomPolicyDto policy;
    public int myTotal;
    public boolean entered;
    public List<TimeRoomQuestStateDto> quests;

    public TimeRoomStateDto(Long eventId, String status, LocalDateTime startAt, LocalDateTime endAt,
                            LocalDateTime serverNow, int myDrops, TimeRoomPolicyDto policy, int myTotal,
                            boolean entered, List<TimeRoomQuestStateDto> quests) {
        this.eventId = eventId;
        this.status = status;
        this.startAt = startAt;
        this.endAt = endAt;
        this.serverNow = serverNow;
        this.myDrops = myDrops;
        this.policy = policy;
        this.myTotal = myTotal;
        this.entered = entered;
        this.quests = quests;
    }
}
