package com.vgc.controller.timeroom;

import com.vgc.entity.User;
import com.vgc.entity.timeroom.TimeRoomAward;
import com.vgc.entity.timeroom.TimeRoomEntry;
import com.vgc.repository.UserRepository;
import com.vgc.repository.timeroom.TimeRoomEntryRepository;
import com.vgc.service.timeroom.TimeRoomAwardService;
import com.vgc.dto.timeroom.WishGradeItem;
import com.vgc.dto.timeroom.WishGradesResponse;
import com.vgc.service.timeroom.TimeRoomReviewService;
import com.vgc.service.timeroom.wishai.WishAiAdminService;
import com.vgc.service.timeroom.wishai.WishAiGradingService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
    private final TimeRoomReviewService reviewService;
    private final WishAiGradingService wishGradingService;
    private final WishAiAdminService wishAiAdminService;

    public TimeRoomAdminController(TimeRoomAwardService awardService,
                                   TimeRoomEntryRepository entryRepository,
                                   UserRepository userRepository,
                                   TimeRoomReviewService reviewService,
                                   WishAiGradingService wishGradingService,
                                   WishAiAdminService wishAiAdminService) {
        this.awardService = awardService;
        this.entryRepository = entryRepository;
        this.userRepository = userRepository;
        this.reviewService = reviewService;
        this.wishGradingService = wishGradingService;
        this.wishAiAdminService = wishAiAdminService;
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

    /**
     * 부정 의심 검토 화면 데이터: 퀘스트별 원본/조정 순위, 확정 상태, 활성 제외 목록.
     */
    @GetMapping("/review")
    public TimeRoomReviewService.ReviewView review(@PathVariable Long eventId, Authentication auth) {
        requireAdmin(auth);
        return reviewService.review(eventId);
    }

    /**
     * 시도(또는 TERRITORY 사용자) 제외 추가. 같은 활성 제외가 있으면 기존 행을 돌려준다.
     */
    @PostMapping("/exclusions")
    public TimeRoomReviewService.ExclusionView addExclusion(@PathVariable Long eventId,
                                                            @RequestBody TimeRoomReviewService.ExclusionRequest request,
                                                            Authentication auth) {
        User admin = requireAdmin(auth);
        return reviewService.addExclusion(eventId, admin.getId(), request);
    }

    /**
     * 제외 취소 (소프트 삭제). 이미 취소된 경우 200 으로 현재 상태를 돌려준다.
     */
    @DeleteMapping("/exclusions/{exclusionId}")
    public TimeRoomReviewService.ExclusionView revokeExclusion(@PathVariable Long eventId,
                                                               @PathVariable Long exclusionId,
                                                               Authentication auth) {
        User admin = requireAdmin(auth);
        return reviewService.revokeExclusion(eventId, admin.getId(), exclusionId);
    }

    /**
     * 퀘스트 1위 확정 (이벤트 종료 후, 조정 후 현재 1위를 저장). 재확정은 덮어쓴다.
     */
    @PostMapping("/quests/{questKey}/confirm")
    public TimeRoomReviewService.ConfirmedView confirmQuest(@PathVariable Long eventId,
                                                            @PathVariable String questKey,
                                                            Authentication auth) {
        User admin = requireAdmin(auth);
        return reviewService.confirm(eventId, admin.getId(), questKey.trim());
    }

    /**
     * 퀘스트 1위 확정 취소. 시상 확정 후에는 409.
     */
    @DeleteMapping("/quests/{questKey}/confirm")
    public Map<String, Object> unconfirmQuest(@PathVariable Long eventId,
                                              @PathVariable String questKey,
                                              Authentication auth) {
        requireAdmin(auth);
        reviewService.unconfirm(eventId, questKey.trim());
        return Map.of("questKey", questKey.trim(), "confirmed", false);
    }

    /**
     * 덕담 AI 채점 현황 + 목록 (관리자 검토용).
     */
    @GetMapping("/wishes/grades")
    public WishGradesResponse getWishGrades(@PathVariable Long eventId, Authentication auth) {
        requireAdmin(auth);
        return wishAiAdminService.listGrades(eventId, wishGradingService.isEnabled());
    }

    /**
     * 덕담 한 건 재채점 (FAILED/완료 건 모두 PENDING 으로 되돌려 다시 채점). 204.
     */
    @PostMapping("/wishes/{wishId}/regrade")
    public ResponseEntity<Void> regradeWish(@PathVariable Long eventId,
                                            @PathVariable Long wishId,
                                            Authentication auth) {
        requireAdmin(auth);
        requireWishInEvent(eventId, wishId);
        wishGradingService.regrade(wishId);
        return ResponseEntity.noContent().build();
    }

    /**
     * 미완료(PENDING/FAILED/NULL) 덕담 일괄 재채점 큐 등록. 반환: {queued: n}
     */
    @PostMapping("/wishes/regrade-outstanding")
    public Map<String, Object> regradeOutstandingWishes(@PathVariable Long eventId, Authentication auth) {
        requireAdmin(auth);
        int queued = wishGradingService.regradeOutstanding(eventId);
        return Map.of("queued", queued);
    }

    /**
     * 덕담 가산점 수동 조정 (bonus null 이면 조정 해제, 0~50). 200 + 채점 항목.
     */
    @PutMapping("/wishes/{wishId}/override")
    public WishGradeItem overrideWishBonus(@PathVariable Long eventId,
                                           @PathVariable Long wishId,
                                           @RequestBody WishOverrideRequest request,
                                           Authentication auth) {
        requireAdmin(auth);
        requireWishInEvent(eventId, wishId);
        try {
            wishGradingService.setOverride(wishId, request.bonus());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
        return wishAiAdminService.findItem(eventId, wishId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "감사를 찾을 수 없습니다."));
    }

    /** 다른 이벤트의 덕담을 이 경로로 건드리지 못하게 막는다. */
    private void requireWishInEvent(Long eventId, Long wishId) {
        if (wishAiAdminService.findItem(eventId, wishId).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "감사를 찾을 수 없습니다.");
        }
    }

    // ===== DTO =====

    record WishOverrideRequest(Integer bonus) {}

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
