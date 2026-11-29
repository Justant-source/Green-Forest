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

    public TimeRoomQuestStateDto(String key, String title, String description, String type,
                                 boolean retryable, int myBest, int attempts, int nextAttemptCost) {
        this.key = key;
        this.title = title;
        this.description = description;
        this.type = type;
        this.retryable = retryable;
        this.myBest = myBest;
        this.attempts = attempts;
        this.nextAttemptCost = nextAttemptCost;
    }
}
