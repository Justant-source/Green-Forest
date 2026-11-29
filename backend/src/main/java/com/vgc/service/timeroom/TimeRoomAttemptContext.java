package com.vgc.service.timeroom;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * @param startPayload 서버가 start() 시점에 저장한 값. start() 호출 시점에는 빈 Map 이고,
 *                     start() 가 돌려준 Map 전체(클라이언트 비공개 키 포함 가능)가 저장되어 score() 에서 돌아온다.
 *                     클라이언트에는 키가 "_" 로 시작하는 항목을 제외하고 내려간다.
 */
public record TimeRoomAttemptContext(
        Long eventId,
        Long userId,
        Long attemptId,
        int attemptNo,
        LocalDateTime startedAt,
        LocalDateTime submittedAt,
        Map<String, Object> startPayload) {
}
