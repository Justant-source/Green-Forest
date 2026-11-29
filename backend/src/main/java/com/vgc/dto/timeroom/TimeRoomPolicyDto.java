package com.vgc.dto.timeroom;

public class TimeRoomPolicyDto {
    public int retryCost;
    public int topViewCost;

    public TimeRoomPolicyDto(int retryCost, int topViewCost) {
        this.retryCost = retryCost;
        this.topViewCost = topViewCost;
    }
}
