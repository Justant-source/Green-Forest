package com.vgc.service.timeroom.quest;

import com.vgc.service.timeroom.TimeRoomAttemptContext;

import java.time.temporal.ChronoUnit;
import java.util.Map;

/**
 * 시간 기반 미니게임 공용 경과시간 규칙.
 *
 * serverElapsed = ctx.startedAt ~ ctx.submittedAt (ms).
 * - 서버가 "시작" 버튼(/begin)을 기록한 경우(_begun = TRUE)에만 클라이언트 clientElapsedMs 를 검토한다.
 *   그럴듯하면(0 < c, serverElapsed - maxFasterMs <= c <= serverElapsed + 50) 클라이언트 값을 사용한다.
 *   serverElapsed 는 /begin 수신 시각 ~ /submit 수신 시각이고, 클라이언트 값은 버튼 누름 ~ 버튼 누름이다.
 *   두 값의 차이는 /begin 과 /submit 의 네트워크 지연 차이뿐이므로 허용폭(maxFasterMs)은 지연을 용서하는 용도다.
 *   기본 1000ms, 정밀도가 점수를 좌우하는 퀘스트(STOP_WATCH)는 더 좁게(400ms) 넘긴다.
 * - 그 밖의 경우(미시작, 값 없음, 비정상 값)는 항상 serverElapsed 를 사용한다. 0 으로 떨어뜨리지 않는다.
 */
final class ElapsedTime {

    static final long CLIENT_MAX_FASTER_MS = 1000; // /begin 지연 등으로 클라이언트가 더 짧게 잡힐 수 있는 기본 허용폭(2026-12-01 3000 → 1000)
    static final long CLIENT_MAX_SLOWER_MS = 50;   // 클라이언트가 서버보다 길게 잡히는 것은 최대 50ms 까지만 허용

    private ElapsedTime() {
    }

    static long serverMs(TimeRoomAttemptContext ctx) {
        return ChronoUnit.MILLIS.between(ctx.startedAt(), ctx.submittedAt());
    }

    static boolean isBegun(TimeRoomAttemptContext ctx) {
        Map<String, Object> payload = ctx.startPayload();
        return payload != null && Boolean.TRUE.equals(payload.get("_begun"));
    }

    /** 사용할 경과시간(ms)을 결정한다. clientElapsedObj 는 submission 의 clientElapsedMs 원본 값(없으면 null). */
    static long resolve(TimeRoomAttemptContext ctx, Object clientElapsedObj) {
        return resolve(ctx, clientElapsedObj, CLIENT_MAX_FASTER_MS);
    }

    /** maxFasterMs: 클라이언트 값이 서버 값보다 짧을 수 있는 최대 폭(퀘스트별). */
    static long resolve(TimeRoomAttemptContext ctx, Object clientElapsedObj, long maxFasterMs) {
        long server = serverMs(ctx);
        if (!isBegun(ctx) || !(clientElapsedObj instanceof Number n)) {
            return server;
        }
        long client = n.longValue();
        if (client > 0 && client >= server - maxFasterMs && client <= server + CLIENT_MAX_SLOWER_MS) {
            return client;
        }
        return server;
    }
}
