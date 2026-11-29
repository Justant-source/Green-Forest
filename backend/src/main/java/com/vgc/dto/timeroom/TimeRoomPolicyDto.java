package com.vgc.dto.timeroom;

public class TimeRoomPolicyDto {
    public int retryCost;
    public int firstViewCost;

    public TimeRoomPolicyDto(int retryCost, int firstViewCost) {
        this.retryCost = retryCost;
        this.firstViewCost = firstViewCost;
    }
}
