package com.vgc.dto.timeroom;

public class TimeRoomAttemptSubmitDto {
    public Integer score;
    public int best;
    public boolean improved;

    public TimeRoomAttemptSubmitDto(Integer score, int best, boolean improved) {
        this.score = score;
        this.best = best;
        this.improved = improved;
    }
}
