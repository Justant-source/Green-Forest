package com.vgc.controller.timeroom;

import com.vgc.entity.User;
import com.vgc.repository.UserRepository;
import com.vgc.service.timeroom.TimeRoomSuspicionService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * 시간의 방 봇 의심 리포트 (관리자 전용, 읽기 전용).
 */
@RestController
@RequestMapping("/api/admin/time-room/{eventId}")
public class TimeRoomSuspicionController {

    private final TimeRoomSuspicionService suspicionService;
    private final UserRepository userRepository;

    public TimeRoomSuspicionController(TimeRoomSuspicionService suspicionService, UserRepository userRepository) {
        this.suspicionService = suspicionService;
        this.userRepository = userRepository;
    }

    private User requireAdmin(Authentication auth) {
        if (auth == null || auth.getName() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다.");
        }
        User user = userRepository.findByEmail(auth.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "사용자를 찾을 수 없습니다."));
        if (!"ADMIN".equals(user.getRole())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "관리자 권한이 필요합니다.");
        }
        return user;
    }

    /** GET /api/admin/time-room/{eventId}/suspicion?questKey=MEMORY_CARDS|STOP_WATCH|NUMBER_GRID|TERRITORY */
    @GetMapping("/suspicion")
    public TimeRoomSuspicionService.SuspicionReport suspicion(@PathVariable Long eventId,
                                                              @RequestParam String questKey,
                                                              Authentication auth) {
        requireAdmin(auth);
        return suspicionService.report(eventId, questKey);
    }
}
