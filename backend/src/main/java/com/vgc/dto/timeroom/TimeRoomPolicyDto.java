package com.vgc.dto.timeroom;

public class TimeRoomPolicyDto {
    public int retryCost;
    public int secondViewCost;
    public int selfViewCost;

    public TimeRoomPolicyDto(int retryCost, int secondViewCost, int selfViewCost) {
        this.retryCost = retryCost;
        this.secondViewCost = secondViewCost;
        this.selfViewCost = selfViewCost;
    }
}
