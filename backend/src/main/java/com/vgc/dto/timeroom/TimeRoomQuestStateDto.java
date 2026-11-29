package com.vgc.dto.timeroom;

public class TimeRoomQuestStateDto {
    public String key;
    public String title;
    public String description;
    public String type;
    public boolean retryable;
    public int myBest;
    public int attempts;
    public int nextAttemptCost;
    public boolean locked;
    public long openAtMs;

    public TimeRoomQuestStateDto(String key, String title, String description, String type,
                                 boolean retryable, int myBest, int attempts, int nextAttemptCost,
                                 boolean locked, long openAtMs) {
        this.key = key;
        this.title = title;
        this.description = description;
        this.type = type;
        this.retryable = retryable;
        this.myBest = myBest;
        this.attempts = attempts;
        this.nextAttemptCost = nextAttemptCost;
        this.locked = locked;
        this.openAtMs = openAtMs;
    }
}
