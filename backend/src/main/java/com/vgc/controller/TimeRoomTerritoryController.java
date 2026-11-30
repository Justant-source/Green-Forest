package com.vgc.controller;

import com.vgc.entity.User;
import com.vgc.repository.UserRepository;
import com.vgc.service.timeroom.TimeRoomBoardInitializer;
import com.vgc.service.timeroom.TimeRoomSuspicionService;
import com.vgc.service.timeroom.TimeRoomTerritoryService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

/**
 * 시간 조각 점령전(TERRITORY) API.
 * 보드 조회 및 셀 점유 처리.
 */
@RestController
@RequestMapping("/api/time-room/{eventId}/territory")
public class TimeRoomTerritoryController {
    private final TimeRoomTerritoryService territoryService;
    private final UserRepository userRepository;
    private final TimeRoomBoardInitializer boardInitializer;
    private final TimeRoomSuspicionService suspicionService;

    public TimeRoomTerritoryController(TimeRoomTerritoryService territoryService,
                                      UserRepository userRepository,
                                      TimeRoomBoardInitializer boardInitializer,
                                      TimeRoomSuspicionService suspicionService) {
        this.boardInitializer = boardInitializer;
        this.suspicionService = suspicionService;
        this.territoryService = territoryService;
        this.userRepository = userRepository;
    }

    private User getCurrentUser(Authentication auth) {
        return userRepository.findByEmail(auth.getName())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다."));
    }

    /**
     * GET /api/time-room/{eventId}/territory
     * 보드 상태 조회 (공개 정보 + 현재 사용자의 개인 정보).
     */
    @GetMapping
    public ResponseEntity<?> getBoard(@PathVariable Long eventId, Authentication auth) {
        User user = getCurrentUser(auth);
        suspicionService.recordBoardGet(eventId, user.getId());
        boardInitializer.ensure(eventId);
        var board = territoryService.getBoard(eventId, user);
        return ResponseEntity.ok(board);
    }

    /**
     * POST /api/time-room/{eventId}/territory/claim
     * 셀 점유 요청.
     * Body: { "cell": <int> }
     * Response: 갱신된 보드 상태.
     */
    @PostMapping("/claim")
    public ResponseEntity<?> claimCell(@PathVariable Long eventId,
                                       @RequestBody Map<String, Object> body,
                                       Authentication auth) {
        User user = getCurrentUser(auth);
        suspicionService.recordClaimCall(eventId, user.getId(), Boolean.FALSE.equals(body.get("trusted")));
        try {
            return doClaim(eventId, user, body);
        } catch (ResponseStatusException e) {
            if (e.getStatusCode().is4xxClientError()) {
                suspicionService.recordRejectedClaim(eventId, user.getId());
            }
            throw e;
        }
    }

    private ResponseEntity<?> doClaim(Long eventId, User user, Map<String, Object> body) {
        Object cellObj = body.get("cell");
        if (cellObj == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "cell 필드가 없습니다.");
        }

        int cellIndex;
        try {
            cellIndex = ((Number) cellObj).intValue();
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "cell은 정수여야 합니다.");
        }

        boardInitializer.ensure(eventId);
        try {
            return ResponseEntity.ok(territoryService.claimCell(eventId, user, cellIndex));
        } catch (org.springframework.dao.PessimisticLockingFailureException e) {
            // 드문 DB 잠금 경합(교착 등): 서버 오류 대신 다시 시도하도록 안내
            throw new ResponseStatusException(HttpStatus.CONFLICT, "접속이 몰려 처리하지 못했어요. 다시 눌러주세요.");
        }
    }
}
