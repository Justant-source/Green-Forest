package com.vgc.controller;

import com.vgc.dto.timeroom.*;
import com.vgc.entity.User;
import com.vgc.repository.UserRepository;
import com.vgc.service.timeroom.TimeRoomService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
                                         Authentication auth,
                                         @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        User user = getCurrentUser(auth);
        TimeRoomAttemptStartDto dto = timeRoomService.startAttempt(eventId, user, key, idempotencyKey);
        return ResponseEntity.ok(dto);
    }

    /**
     * POST /api/time-room/{eventId}/quests/{key}/attempts/{attemptId}/submit
     */
    @PostMapping("/{eventId}/quests/{key}/attempts/{attemptId}/submit")
    public ResponseEntity<?> submitAttempt(@PathVariable Long eventId, @PathVariable String key,
                                          @PathVariable Long attemptId,
                                          @RequestBody Map<String, Object> body,
                                          Authentication auth) {
        User user = getCurrentUser(auth);
        Map<String, Object> submission = (Map<String, Object>) body.get("submission");
        if (submission == null) {
            submission = new java.util.HashMap<>();
        }

        TimeRoomAttemptSubmitDto dto = timeRoomService.submitAttempt(eventId, user, attemptId, submission);
        return ResponseEntity.ok(dto);
    }

    /**
     * POST /api/time-room/{eventId}/ranking/second
     * 헤더 Idempotency-Key (선택) 지원.
     */
    @PostMapping("/{eventId}/ranking/second")
    public ResponseEntity<?> viewSecondRank(@PathVariable Long eventId,
                                           @RequestBody Map<String, String> body,
                                           Authentication auth,
                                           @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        User user = getCurrentUser(auth);
        String questKey = body.getOrDefault("questKey", "OVERALL");

        TimeRoomSecondRankDto dto = timeRoomService.viewSecondRank(eventId, user, questKey, idempotencyKey);
        return ResponseEntity.ok(dto);
    }

    /**
     * POST /api/time-room/{eventId}/ranking/me
     * 헤더 Idempotency-Key (선택) 지원.
     */
    @PostMapping("/{eventId}/ranking/me")
    public ResponseEntity<?> viewMyRank(@PathVariable Long eventId,
                                       @RequestBody Map<String, String> body,
                                       Authentication auth,
                                       @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        User user = getCurrentUser(auth);
        String questKey = body.getOrDefault("questKey", "OVERALL");

        TimeRoomMyRankDto dto = timeRoomService.viewMyRank(eventId, user, questKey, idempotencyKey);
        return ResponseEntity.ok(dto);
    }
}
