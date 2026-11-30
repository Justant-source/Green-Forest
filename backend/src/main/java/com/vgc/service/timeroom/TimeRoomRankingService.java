package com.vgc.service.timeroom;

import com.vgc.entity.timeroom.TimeRoomBest;
import com.vgc.repository.timeroom.TimeRoomBestRepository;
import com.vgc.repository.timeroom.TimeRoomWishRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.time.LocalDateTime;

/**
 * 시간의 방 랭킹 조회 (F 에이전트가 사용).
 * 퀘스트별, 종합 랭킹 제공.
 */
@Service
public class TimeRoomRankingService {
    private final TimeRoomBestRepository bestRepository;
    private final TimeRoomReviewService reviewService;
    private final TimeRoomWishRepository wishRepository;

    public TimeRoomRankingService(TimeRoomBestRepository bestRepository, TimeRoomReviewService reviewService,
                                  TimeRoomWishRepository wishRepository) {
        this.bestRepository = bestRepository;
        this.reviewService = reviewService;
        this.wishRepository = wishRepository;
    }

    /** 덕담 랭킹 표시용: userId -> {보낸 상대 수, 보내 준 사람 수}. 없는 사용자는 {0, 0}. */
    @Transactional(readOnly = true)
    public java.util.Map<Long, int[]> wishCounts(Long eventId) {
        java.util.Map<Long, int[]> m = new java.util.HashMap<>();
        for (Object[] r : wishRepository.countSentRecipientsByUser(eventId)) {
            m.computeIfAbsent((Long) r[0], k -> new int[2])[0] = ((Number) r[1]).intValue();
        }
        for (Object[] r : wishRepository.countReceivedSendersByUser(eventId)) {
            m.computeIfAbsent((Long) r[0], k -> new int[2])[1] = ((Number) r[1]).intValue();
        }
        return m;
    }

    /**
     * 공개 랭킹 (관리자 검토 확정 여부에 따라 조정 후/원본 순위). 확정이 없으면 원본 순위와 동일.
     * GOOD_WORDS 는 저장된 점수 순위 (검토·시상 대상 아님).
     */
    @Transactional(readOnly = true)
    public List<RankRow> publicRanking(Long eventId, String questKey) {
        return reviewService.publicRanking(eventId, questKey);
    }

    /**
     * 특정 퀘스트의 랭킹 (점수 내림차순, 동점 시 achievedAt 내림차순 = 더 최근에 그 점수를 낸 사람이 위).
     * GOOD_WORDS 퀘스트는 랭킹이 없으므로 빈 목록을 반환한다.
     */
    @Transactional(readOnly = true)
    public List<RankRow> questRanking(Long eventId, String questKey) {
        // GOOD_WORDS 퀘스트는 퀘스트별 랭킹을 제공하지 않음
        if ("GOOD_WORDS".equals(questKey)) {
            return java.util.Collections.emptyList();
        }

        return bestRepository.findQuestRanking(eventId, questKey).stream()
            .map(b -> new RankRow(b.getUser().getId(), b.getBestScore(), b.getAchievedAt()))
            .toList();
    }

    /**
     * 종합 랭킹 (5개 최고점 합산, 동점 시 마지막 달성 시각 빠른 순).
     */
    @Transactional(readOnly = true)
    public List<RankRow> overallRanking(Long eventId) {
        List<Long> userIds = bestRepository.findOverallRankingUserIds(eventId);

        return userIds.stream()
            .map(userId -> {
                List<TimeRoomBest> bests = bestRepository.findAllByEventIdAndUserId(eventId, userId);
                int totalScore = bests.stream().mapToInt(TimeRoomBest::getBestScore).sum();
                LocalDateTime latestAt = bests.stream()
                    .map(TimeRoomBest::getAchievedAt)
                    .max(LocalDateTime::compareTo)
                    .orElse(LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul")));
                return new RankRow(userId, totalScore, latestAt);
            })
            .toList();
    }

    /**
     * 랭킹 행 (userId, score, achievedAt).
     */
    public record RankRow(Long userId, int score, LocalDateTime achievedAt) {}
}
