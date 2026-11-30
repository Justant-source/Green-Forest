package com.vgc.service.timeroom;

import com.vgc.entity.User;
import com.vgc.entity.timeroom.TimeRoomBest;
import com.vgc.repository.timeroom.TimeRoomBestRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;

/**
 * 시간의 방 점수 기록 (TimeRoomService 내 호출).
 * 최고점만 유지. 최고점과 같은 점수를 다시 내면 achievedAt 을 새 시각으로 갱신(recordScore).
 * 순위 동점은 achievedAt 이 최근인 사람이 위 — 나중에 같은 점수를 낸 사람이 1위를 가져간다.
 * 최고점 갱신 시: best 행 FOR UPDATE로 로드 → 갱신.
 * unique 위반 시 1회 재시도 (동시 insert 경합).
 */
@Service
public class TimeRoomScoreService {
    private final TimeRoomBestRepository bestRepository;

    public TimeRoomScoreService(TimeRoomBestRepository bestRepository) {
        this.bestRepository = bestRepository;
    }

    /**
     * 사용자의 점수를 무조건 덮어씀 (setScore).
     * recordScore와 달리 최고점 비교 없이 현재 점수로 갱신.
     * achievedAt은 점수 값이 변경될 때만 업데이트.
     */
    @Transactional
    public void setScore(Long eventId, User user, String questKey, int score, LocalDateTime at) {
        overwriteScore(eventId, user, questKey, Math.max(0, Math.min(score, TimeRoomPolicy.MAX_SCORE)), at);
    }

    /**
     * {@link #setScore} 와 같지만 1000점 상한을 두지 않는다 (0 미만만 0 으로).
     * GOOD_WORDS 는 받은 덕담 가산으로 1000점을 넘을 수 있다 (2026-11-30 사용자 결정).
     */
    @Transactional
    public void setScoreUncapped(Long eventId, User user, String questKey, int score, LocalDateTime at) {
        overwriteScore(eventId, user, questKey, Math.max(0, score), at);
    }

    private void overwriteScore(Long eventId, User user, String questKey, int score, LocalDateTime at) {

        // best 행 FOR UPDATE로 조회
        var best = bestRepository.findForUpdateByEventIdAndUserIdAndQuestKey(eventId, user.getId(), questKey);

        if (best.isEmpty()) {
            // 신규 기록
            try {
                TimeRoomBest newBest = new TimeRoomBest(eventId, user, questKey, score, at, 1);
                bestRepository.save(newBest);
            } catch (DataIntegrityViolationException e) {
                // 동시 insert 경합 → 1회 재시도
                var retry = bestRepository.findForUpdateByEventIdAndUserIdAndQuestKey(eventId, user.getId(), questKey);
                if (retry.isPresent()) {
                    TimeRoomBest existing = retry.get();
                    if (score != existing.getBestScore()) {
                        existing.setBestScore(score);
                        existing.setAchievedAt(at);
                    }
                    existing.setAttempts(existing.getAttempts() + 1);
                    bestRepository.save(existing);
                } else {
                    throw e;
                }
            }
        } else {
            TimeRoomBest existing = best.get();
            if (score != existing.getBestScore()) {
                existing.setBestScore(score);
                existing.setAchievedAt(at);
            }
            existing.setAttempts(existing.getAttempts() + 1);
            bestRepository.save(existing);
        }
    }

    /**
     * 사용자의 점수를 기록 또는 갱신 (최고점만 유지).
     * @return 최고점이 갱신되었는지 여부
     */
    @Transactional
    public boolean recordScore(Long eventId, User user, String questKey, int score, LocalDateTime at) {
        score = Math.max(0, Math.min(score, TimeRoomPolicy.MAX_SCORE));

        // best 행 FOR UPDATE로 조회 (동시성 보장)
        var best = bestRepository.findForUpdateByEventIdAndUserIdAndQuestKey(eventId, user.getId(), questKey);

        if (best.isEmpty()) {
            // 신규 기록 시도
            try {
                TimeRoomBest newBest = new TimeRoomBest(eventId, user, questKey, score, at, 1);
                bestRepository.save(newBest);
                return score > 0;
            } catch (DataIntegrityViolationException e) {
                // 동시 insert 경합 → 1회 재시도
                var retry = bestRepository.findForUpdateByEventIdAndUserIdAndQuestKey(eventId, user.getId(), questKey);
                if (retry.isPresent()) {
                    TimeRoomBest existing = retry.get();
                    if (score > existing.getBestScore()) {
                        existing.setBestScore(score);
                        existing.setAchievedAt(at);
                        existing.setAttempts(existing.getAttempts() + 1);
                        bestRepository.save(existing);
                        return true;
                    } else {
                        if (score == existing.getBestScore() && score > 0) existing.setAchievedAt(at); // 동점 재달성
                        existing.setAttempts(existing.getAttempts() + 1);
                        bestRepository.save(existing);
                        return false;
                    }
                }
                throw e;
            }
        } else {
            TimeRoomBest existing = best.get();
            if (score > existing.getBestScore()) {
                // 최고점 갱신
                existing.setBestScore(score);
                existing.setAchievedAt(at);
                existing.setAttempts(existing.getAttempts() + 1);
                bestRepository.save(existing);
                return true;
            } else {
                // 최고점 미갱신. 최고점과 같은 점수를 다시 내면 달성 시각을 지금으로 → 동점자 중 맨 위
                if (score == existing.getBestScore() && score > 0) existing.setAchievedAt(at);
                existing.setAttempts(existing.getAttempts() + 1);
                bestRepository.save(existing);
                return false;
            }
        }
    }
}
