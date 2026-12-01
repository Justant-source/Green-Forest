package com.vgc.dto.timeroom;

/**
 * 요청 출처 기록용(부정 사용 사후 조사). 둘 다 null 일 수 있다.
 * ip 는 최대 64자, userAgent 는 최대 300자로 잘라 저장한다.
 */
public record TimeRoomClientInfo(String ip, String userAgent) {
    public static final TimeRoomClientInfo NONE = new TimeRoomClientInfo(null, null);

    public static String truncate(String v, int max) {
        if (v == null) return null;
        String t = v.trim();
        if (t.isEmpty()) return null;
        return t.length() > max ? t.substring(0, max) : t;
    }
}
