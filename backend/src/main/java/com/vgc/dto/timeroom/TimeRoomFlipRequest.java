package com.vgc.dto.timeroom;

/** 기억의 조각 카드 뒤집기 요청. index: 0..15, seq: 클라이언트가 아는 지금까지의 뒤집기 수(순서/재시도 판별용, 선택). */
public class TimeRoomFlipRequest {
    public Integer index;
    public Integer seq;
}
