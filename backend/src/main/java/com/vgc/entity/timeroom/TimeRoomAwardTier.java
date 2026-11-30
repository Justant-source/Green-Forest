package com.vgc.entity.timeroom;

public enum TimeRoomAwardTier {
    FIRST("1등", "호텔 숙박권"),
    SECOND("2등", "텀블러"),
    PARTICIPANT("3등", "트리"); // 한 번이라도 참여한 사람 전원

    private final String label;
    private final String prizeName;

    TimeRoomAwardTier(String label, String prizeName) {
        this.label = label;
        this.prizeName = prizeName;
    }

    public String getPrizeName() {
        return prizeName;
    }

    public String getLabel() {
        return label;
    }
}
