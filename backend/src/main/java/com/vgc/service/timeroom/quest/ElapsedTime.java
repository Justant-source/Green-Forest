package com.vgc.service.timeroom.quest;

import com.vgc.service.timeroom.TimeRoomAttemptContext;

import java.time.temporal.ChronoUnit;
import java.util.Map;

/**
 * 시간 기반 미니게임 공용 경과시간 규칙.
 *
 * serverElapsed = ctx.startedAt ~ ctx.submittedAt (ms).
 * - 서버가 "시작" 버튼(/begin)을 기록한 경우(_begun = TRUE)에만 클라이언트 clientElapsedMs 를 검토한다.
 *   그럴듯하면(0 < c, serverElapsed - 3000 <= c <= serverElapsed + 50) 클라이언트 값을 사용한다.
 * - 그 밖의 경우(미시작, 값 없음, 비정상 값)는 항상 serverElapsed 를 사용한다. 0 으로 떨어뜨리지 않는다.
 */
final class ElapsedTime {

    static final long CLIENT_MAX_FASTER_MS = 3000; // 네트워크 왕복 등으로 클라이언트가 더 짧게 잡힐 수 있는 허용폭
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
        long server = serverMs(ctx);
        if (!isBegun(ctx) || !(clientElapsedObj instanceof Number n)) {
            return server;
        }
        long client = n.longValue();
        if (client > 0 && client >= server - CLIENT_MAX_FASTER_MS && client <= server + CLIENT_MAX_SLOWER_MS) {
            return client;
        }
        return server;
    }
}
