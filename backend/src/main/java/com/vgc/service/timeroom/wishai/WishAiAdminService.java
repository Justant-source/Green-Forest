package com.vgc.service.timeroom.wishai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vgc.dto.timeroom.WishGradeItem;
import com.vgc.dto.timeroom.WishGradesResponse;
import com.vgc.entity.timeroom.TimeRoomWish;
import com.vgc.entity.timeroom.WishAiStatus;
import com.vgc.repository.timeroom.TimeRoomWishRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * 관리자 덕담 AI 채점 조회 (읽기 전용).
 * 채점 실행·재채점·조정은 WishAiGradingService 가 맡는다.
 */
@Service
public class WishAiAdminService {

    private final TimeRoomWishRepository wishRepository;
    private final ObjectMapper objectMapper;

    public WishAiAdminService(TimeRoomWishRepository wishRepository, ObjectMapper objectMapper) {
        this.wishRepository = wishRepository;
        this.objectMapper = objectMapper;
    }

    /**
     * 이벤트의 덕담 채점 현황 + 목록 (createdAt ASC).
     * ai_status NULL 은 레거시 행이라 pending 으로 센다.
     */
    @Transactional(readOnly = true)
    public WishGradesResponse listGrades(Long eventId, boolean enabled) {
        List<TimeRoomWish> wishes = wishRepository.findAllByEventIdWithUsers(eventId);

        int pending = 0, grading = 0, done = 0, failed = 0;
        for (TimeRoomWish w : wishes) {
            WishAiStatus s = w.getAiStatus();
            if (s == null || s == WishAiStatus.PENDING) pending++;
            else if (s == WishAiStatus.GRADING) grading++;
            else if (s == WishAiStatus.DONE) done++;
            else if (s == WishAiStatus.FAILED) failed++;
        }

        List<WishGradeItem> items = wishes.stream().map(this::toItem).toList();
        WishGradesResponse.Summary summary =
                new WishGradesResponse.Summary(pending, grading, done, failed, wishes.size());
        return new WishGradesResponse(enabled, summary, items);
    }

    /** 덕담 한 건의 채점 항목. 이벤트 안에 없으면 empty. */
    @Transactional(readOnly = true)
    public Optional<WishGradeItem> findItem(Long eventId, Long wishId) {
        return wishRepository.findAllByEventIdWithUsers(eventId).stream()
                .filter(w -> wishId.equals(w.getId()))
                .findFirst()
                .map(this::toItem);
    }

    private WishGradeItem toItem(TimeRoomWish w) {
        WishAiStatus status = w.getAiStatus();
        return new WishGradeItem(
                w.getId(),
                w.getFromUser().getId(),
                w.getFromUser().getName(),
                w.getFromUser().getNickname(),
                w.getToUser().getId(),
                w.getToUser().getName(),
                w.getToUser().getNickname(),
                w.getMessage(),
                w.getCreatedAt(),
                status == null ? WishAiStatus.PENDING.name() : status.name(),
                w.getAiAttempts(),
                w.getAiBonus(),
                w.getAiOverrideBonus(),
                WishAiScoring.effectiveBonus(w),
                WishAiScoring.pointsOf(w),
                w.getAiGradedAt(),
                parseDetail(w.getAiDetail())
        );
    }

    /** 판정 JSON 을 검증 후 트리로 변환. 깨진 JSON 이면 null (목록 전체는 살린다). */
    private JsonNode parseDetail(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            WishAiVerdict.fromJson(raw);
            return objectMapper.readTree(raw);
        } catch (IllegalArgumentException | IOException e) {
            return null;
        }
    }
}
