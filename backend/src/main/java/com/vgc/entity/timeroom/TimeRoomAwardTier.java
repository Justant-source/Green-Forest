package com.vgc.entity.timeroom;

public enum TimeRoomAwardTier {
    FIRST("1등"),
    SECOND("2등"),
    PARTICIPANT("참가상");

    private final String label;

    TimeRoomAwardTier(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
