package com.vgc.controller;

import com.vgc.dto.timeroom.*;
import com.vgc.entity.User;
import com.vgc.repository.UserRepository;
import com.vgc.service.timeroom.TimeRoomService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
@RequestMapping("/api/time-room")
public class TimeRoomController {
    private final TimeRoomService timeRoomService;
    private final UserRepository userRepository;

    public TimeRoomController(TimeRoomService timeRoomService, UserRepository userRepository) {
        this.timeRoomService = timeRoomService;
        this.userRepository = userRepository;
    }

    private User getCurrentUser(Authentication auth) {
        return userRepository.findByEmail(auth.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다."));
    }

    /** 요청 출처(IP, User-Agent). IP 는 CF-Connecting-IP, 없으면 X-Real-IP, 없으면 소켓 주소. */
    private static TimeRoomClientInfo clientInfo(HttpServletRequest req) {
        String ip = TimeRoomClientInfo.truncate(req.getHeader("CF-Connecting-IP"), 64);
        if (ip == null) ip = TimeRoomClientInfo.truncate(req.getHeader("X-Real-IP"), 64);
        if (ip == null) ip = TimeRoomClientInfo.truncate(req.getRemoteAddr(), 64);
        return new TimeRoomClientInfo(ip, TimeRoomClientInfo.truncate(req.getHeader("User-Agent"), 300));
    }

    /**
     * POST /api/time-room/{eventId}/enter
     */
    @PostMapping("/{eventId}/enter")
    public ResponseEntity<?> enter(@PathVariable Long eventId, Authentication auth) {
        User user = getCurrentUser(auth);
        var entry = timeRoomService.enter(eventId, user);
        return ResponseEntity.ok(Map.of(
            "entered", true,
            "enteredAt", entry.getEnteredAt()
        ));
    }

    /**
     * GET /api/time-room/{eventId}/state
     */
    @GetMapping("/{eventId}/state")
    public ResponseEntity<?> state(@PathVariable Long eventId, Authentication auth) {
        User user = getCurrentUser(auth);
        TimeRoomStateDto state = timeRoomService.state(eventId, user);
        return ResponseEntity.ok(state);
    }

    /**
     * POST /api/time-room/{eventId}/quests/{key}/attempts
     * 헤더 Idempotency-Key (선택) 지원.
     */
    @PostMapping("/{eventId}/quests/{key}/attempts")
    public ResponseEntity<?> startAttempt(@PathVariable Long eventId, @PathVariable String key,
                                         Authentication auth, HttpServletRequest request,
                                         @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        User user = getCurrentUser(auth);
        TimeRoomAttemptStartDto dto = timeRoomService.startAttempt(eventId, user, key, idempotencyKey, clientInfo(request));
        return ResponseEntity.ok(dto);
    }

    /**
     * POST /api/time-room/{eventId}/quests/{key}/attempts/{attemptId}/begin
     * 대기 화면을 벗어나 실제 게임을 시작할 때 호출. 채점 기준 시각(_begunAtMs)을 확정한다(멱등).
     */
    @PostMapping("/{eventId}/quests/{key}/attempts/{attemptId}/begin")
    public ResponseEntity<?> beginAttempt(@PathVariable Long eventId, @PathVariable String key,
                                          @PathVariable Long attemptId, Authentication auth) {
        User user = getCurrentUser(auth);
        return ResponseEntity.ok(timeRoomService.beginAttempt(eventId, user, attemptId));
    }

    /**
     * POST /api/time-room/{eventId}/quests/{key}/attempts/{attemptId}/flip
     * 기억의 조각 카드 1장 뒤집기. body {index: 0..15, seq: 지금까지 뒤집은 수(선택)}.
     * 응답 {index, symbol, seq, matched}: matched 는 짝의 두 번째 카드일 때만 true/false, 첫 번째 카드면 null.
     */
    @PostMapping("/{eventId}/quests/{key}/attempts/{attemptId}/flip")
    public ResponseEntity<?> flipCard(@PathVariable Long eventId, @PathVariable String key,
                                      @PathVariable Long attemptId,
                                      @RequestBody TimeRoomFlipRequest body,
                                      Authentication auth) {
        User user = getCurrentUser(auth);
        if (body == null || body.index == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "카드 번호가 필요합니다.");
        }
        return ResponseEntity.ok(timeRoomService.flipCard(eventId, user, key, attemptId, body.index, body.seq));
    }

    /**
     * POST /api/time-room/{eventId}/quests/{key}/attempts/{attemptId}/submit
     */
    @PostMapping("/{eventId}/quests/{key}/attempts/{attemptId}/submit")
    public ResponseEntity<?> submitAttempt(@PathVariable Long eventId, @PathVariable String key,
                                          @PathVariable Long attemptId,
                                          @RequestBody Map<String, Object> body,
                                          Authentication auth, HttpServletRequest request) {
        User user = getCurrentUser(auth);
        Map<String, Object> submission = (Map<String, Object>) body.get("submission");
        if (submission == null) {
            submission = new java.util.HashMap<>();
        }

        TimeRoomAttemptSubmitDto dto = timeRoomService.submitAttempt(eventId, user, attemptId, submission, clientInfo(request));
        return ResponseEntity.ok(dto);
    }

    /**
     * GET /api/time-room/{eventId}/ranking?questKey=...
     * 무료 순위 목록 조회 (1등 점수는 숨김).
     */
    @GetMapping("/{eventId}/ranking")
    public ResponseEntity<?> getRanking(@PathVariable Long eventId,
                                        @RequestParam(defaultValue = "OVERALL") String questKey,
                                        Authentication auth) {
        User user = getCurrentUser(auth);
        TimeRoomRankingDto dto = timeRoomService.getRanking(eventId, user, questKey);
        return ResponseEntity.ok(dto);
    }

    /**
     * POST /api/time-room/{eventId}/ranking/top
     * 순위별 점수 조회 (body: questKey, rank=1~3 기본 1). 유료 10 drops, 1분 해제, Idempotency-Key 지원.
     */
    @PostMapping("/{eventId}/ranking/top")
    public ResponseEntity<?> viewTopRank(@PathVariable Long eventId,
                                          @RequestBody Map<String, String> body,
                                          Authentication auth,
                                          @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        User user = getCurrentUser(auth);
        String questKey = body.getOrDefault("questKey", "OVERALL");

        int rank;
        try {
            rank = Integer.parseInt(body.getOrDefault("rank", "1"));
        } catch (NumberFormatException e) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "rank 는 1~3 이어야 합니다.");
        }
        TimeRoomTopRankDto dto = timeRoomService.viewTopRank(eventId, user, questKey, rank, idempotencyKey);
        return ResponseEntity.ok(dto);
    }
}
