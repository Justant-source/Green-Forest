package com.vgc.controller.timeroom;

import com.vgc.entity.User;
import com.vgc.entity.timeroom.TimeRoomAward;
import com.vgc.entity.timeroom.TimeRoomEntry;
import com.vgc.repository.UserRepository;
import com.vgc.repository.timeroom.TimeRoomEntryRepository;
import com.vgc.service.timeroom.TimeRoomAwardService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

/**
 * 시간의 방 관리자 API 컨트롤러.
 * 시상 산정·확정, 지급 관리, 참가자 관리.
 */
@RestController
@RequestMapping("/api/admin/time-room/{eventId}")
public class TimeRoomAdminController {

    private final TimeRoomAwardService awardService;
    private final TimeRoomEntryRepository entryRepository;
    private final UserRepository userRepository;

    public TimeRoomAdminController(TimeRoomAwardService awardService,
                                   TimeRoomEntryRepository entryRepository,
                                   UserRepository userRepository) {
        this.awardService = awardService;
        this.entryRepository = entryRepository;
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

    /**
     * 종합·퀘스트별 순위 및 시상 미리보기.
     */
    @GetMapping("/results")
    public TimeRoomResultsResponse results(@PathVariable Long eventId, Authentication auth) {
        requireAdmin(auth);

        // 미리보기 계산 (저장 안 함)
        List<TimeRoomAward> preview = awardService.preview(eventId);

        // 계층별 분류
        Map<String, Object> result = new HashMap<>();
        result.put("preview", preview.stream().map(a -> new AwardPreviewDto(
                a.getUser().getId(),
                a.getUser().getNickname(),
                a.getUser().getName(),
                a.getTier().getLabel(),
                a.getQuestKey()
        )).toList());

        return new TimeRoomResultsResponse(result);
    }

    /**
     * 시상 확정 (비관적 락으로 직렬화, 멱등).
     */
    @PostMapping("/awards/finalize")
    public FinalizeAwardsResponse finalizeAwards(@PathVariable Long eventId,
                                                 @RequestParam(defaultValue = "false") boolean force,
                                                 Authentication auth) {
        requireAdmin(auth);

        List<TimeRoomAward> awards = awardService.finalize(eventId, force);

        return new FinalizeAwardsResponse(
                awards.size(),
                (int) awards.stream().filter(a -> "1등".equals(a.getTier().getLabel())).count(),
                (int) awards.stream().filter(a -> "2등".equals(a.getTier().getLabel())).count(),
                (int) awards.stream().filter(a -> "참가상".equals(a.getTier().getLabel())).count()
        );
    }

    /**
     * 퀘스트별 제출 시도 감사 목록 (점수 desc, 제출 asc). raw submission 미포함.
     */
    @GetMapping("/attempts")
    public List<TimeRoomAwardService.AttemptAuditRow> listAttempts(@PathVariable Long eventId,
                                                                   @RequestParam String questKey,
                                                                   @RequestParam(defaultValue = "50") int limit,
                                                                   Authentication auth) {
        requireAdmin(auth);
        if (questKey == null || questKey.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "questKey가 필요합니다.");
        }
        return awardService.listAuditAttempts(eventId, questKey.trim(), limit);
    }

    /**
     * 단일 시도의 전체 _audit (submission 포함).
     */
    @GetMapping("/attempts/{attemptId}")
    public TimeRoomAwardService.AttemptAuditDetail getAttempt(@PathVariable Long eventId,
                                                              @PathVariable Long attemptId,
                                                              Authentication auth) {
        requireAdmin(auth);
        return awardService.getAuditAttempt(eventId, attemptId);
    }

    /**
     * 현재 확정된 시상 목록 (지급 체크 명단).
     */
    @GetMapping("/awards")
    public List<AwardChecklistDto> getAwards(@PathVariable Long eventId, Authentication auth) {
        requireAdmin(auth);

        List<TimeRoomAwardService.TimeRoomAwardDto> dtos = awardService.getDeliveryStatus(eventId);

        return dtos.stream()
                .map(dto -> new AwardChecklistDto(
                        dto.id(),
                        dto.userNickname(),
                        dto.userName(),
                        dto.tierLabel(),
                        dto.questKey(),
                        dto.delivered(),
                        dto.deliveredAt() != null ? dto.deliveredAt().toString() : null
                ))
                .toList();
    }

    /**
     * 배송 상태 토글.
     */
    @PatchMapping("/awards/{id}/delivered")
    public AwardChecklistDto toggleDelivered(@PathVariable Long eventId,
                                              @PathVariable Long id,
                                              Authentication auth) {
        requireAdmin(auth);

        TimeRoomAward award = awardService.toggleDelivered(id);

        return new AwardChecklistDto(
                award.getId(),
                award.getUser().getNickname(),
                award.getUser().getName(),
                award.getTier().getLabel(),
                award.getQuestKey(),
                award.isDelivered(),
                award.getDeliveredAt() != null ? award.getDeliveredAt().toString() : null
        );
    }

    /**
     * 참가자 목록.
     */
    @GetMapping("/entries")
    public List<EntryDto> getEntries(@PathVariable Long eventId, Authentication auth) {
        requireAdmin(auth);

        List<TimeRoomEntry> entries = entryRepository.findAllByEventId(eventId);

        return entries.stream()
                .map(e -> new EntryDto(
                        e.getId(),
                        e.getUser().getId(),
                        e.getUser().getNickname(),
                        e.getUser().getName(),
                        e.getEnteredAt().toString()
                ))
                .toList();
    }

    /**
     * 수동 참가자 추가 (멱등: 중복키 무시).
     */
    @PostMapping("/entries")
    public EntryAddResponse addEntry(@PathVariable Long eventId,
                                      @RequestBody EntryAddRequest request,
                                      Authentication auth) {
        requireAdmin(auth);

        User user = userRepository.findById(request.userId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "사용자를 찾을 수 없습니다."));

        // 중복 확인 (멱등)
        if (entryRepository.findByEventIdAndUserId(eventId, request.userId()).isPresent()) {
            return new EntryAddResponse(true, "이미 참가한 사용자입니다.");
        }

        TimeRoomEntry entry = new TimeRoomEntry(eventId, user, java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul")));
        entryRepository.save(entry);

        return new EntryAddResponse(false, "참가자가 추가되었습니다.");
    }

    /**
     * 미입장자 목록 (전체 활성 사용자 중 미입장자).
     */
    @GetMapping("/non-entrants")
    public List<UserDto> getNonEntrants(@PathVariable Long eventId, Authentication auth) {
        requireAdmin(auth);

        // 모든 활성 사용자 (역할이 USER이고 비활성 아님) - 관리자 제외
        List<User> allUsers = userRepository.findAll();
        Set<Long> enteredUserIds = entryRepository.findAllByEventId(eventId).stream()
                .map(e -> e.getUser().getId())
                .collect(java.util.stream.Collectors.toSet());

        List<UserDto> nonEntrants = new ArrayList<>();
        for (User u : allUsers) {
            // USER 역할, 미입장자, 비활성 계정 제외 (기본값: role=USER)
            if ("USER".equals(u.getRole()) && !enteredUserIds.contains(u.getId())) {
                nonEntrants.add(new UserDto(u.getId(), u.getNickname(), u.getName()));
            }
        }

        return nonEntrants;
    }

    // ===== DTO =====

    record TimeRoomResultsResponse(Map<String, Object> data) {}

    record FinalizeAwardsResponse(
            int totalAwards,
            int firstPlaceCount,
            int secondPlaceCount,
            int participantCount
    ) {}

    record AwardChecklistDto(
            Long id,
            String userNickname,
            String userName,
            String tierLabel,
            String questKey,
            boolean delivered,
            String deliveredAt
    ) {}

    record AwardPreviewDto(
            Long userId,
            String userNickname,
            String userName,
            String tierLabel,
            String questKey
    ) {}

    record EntryDto(
            Long id,
            Long userId,
            String userNickname,
            String userName,
            String enteredAt
    ) {}

    record EntryAddRequest(Long userId) {}

    record EntryAddResponse(boolean isDuplicate, String message) {}

    record UserDto(Long id, String nickname, String name) {}
}
