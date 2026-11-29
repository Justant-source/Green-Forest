package com.vgc.service.timeroom;

import com.vgc.entity.timeroom.TimeRoomBest;
import com.vgc.repository.timeroom.TimeRoomBestRepository;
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

    public TimeRoomRankingService(TimeRoomBestRepository bestRepository) {
        this.bestRepository = bestRepository;
    }

    /**
     * 특정 퀘스트의 랭킹 (점수 내림차순, 동점 시 achievedAt 오름차순).
     */
    @Transactional(readOnly = true)
    public List<RankRow> questRanking(Long eventId, String questKey) {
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
