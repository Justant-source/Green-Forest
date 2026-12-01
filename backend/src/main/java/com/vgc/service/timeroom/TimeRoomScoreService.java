package com.vgc.service.timeroom;

import com.vgc.entity.User;
import com.vgc.entity.timeroom.TimeRoomBest;
import com.vgc.repository.timeroom.TimeRoomBestRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;

/**
 * 시간의 방 점수 기록 (TimeRoomService 내 호출).
 * 최고점만 유지. 최고점과 같은 점수를 다시 내면 achievedAt 을 새 시각으로 갱신(recordScore).
 * 순위 동점은 achievedAt 이 최근인 사람이 위 — 나중에 같은 점수를 낸 사람이 1위를 가져간다.
 * 최고점 갱신 시: best 행 FOR UPDATE로 로드 → 갱신.
 * 신규 행은 INSERT IGNORE 후 FOR UPDATE 재조회(동시 insert 경합에도 트랜잭션이 rollback-only 가 되지 않음).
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
        // lock-then-upsert: 행이 없으면 INSERT IGNORE 로 만든 뒤(경합이 나도 예외 없음) FOR UPDATE 로 다시 읽는다.
        // attempts 는 올리지 않는다: setScore 는 점령전(15초마다 동기화)·감사처럼 "시도" 개념이 없는 퀘스트용이다.
        TimeRoomBest existing = lockOrCreate(eventId, user, questKey, score, at);
        if (score != existing.getBestScore()) {
            existing.setBestScore(score);
            existing.setAchievedAt(at);
            bestRepository.save(existing);
        }
    }

    /** best 행 FOR UPDATE 조회. 없으면 INSERT IGNORE(attempts=0) 후 다시 잠금 조회. */
    private TimeRoomBest lockOrCreate(Long eventId, User user, String questKey, int score, LocalDateTime at) {
        var found = bestRepository.findForUpdateByEventIdAndUserIdAndQuestKey(eventId, user.getId(), questKey);
        if (found.isPresent()) return found.get();
        bestRepository.insertIgnore(eventId, user.getId(), questKey, score, at);
        return bestRepository.findForUpdateByEventIdAndUserIdAndQuestKey(eventId, user.getId(), questKey)
            .orElseThrow(() -> new IllegalStateException("time_room_bests 행 생성 실패"));
    }

    /**
     * 사용자의 점수를 기록 또는 갱신 (최고점만 유지).
     * @return 최고점이 갱신되었는지 여부
     */
    @Transactional
    public boolean recordScore(Long eventId, User user, String questKey, int score, LocalDateTime at) {
        score = Math.max(0, Math.min(score, TimeRoomPolicy.MAX_SCORE));

        // best 행 FOR UPDATE로 조회 (동시성 보장). 없으면 score 0 으로 만든 뒤 아래 로직으로 갱신(신규 기록 = score>0 이면 개선).
        TimeRoomBest existing = lockOrCreate(eventId, user, questKey, 0, at);
        boolean improved = false;
        if (score > existing.getBestScore()) {
            // 최고점 갱신
            existing.setBestScore(score);
            existing.setAchievedAt(at);
            improved = true;
        } else if (score == existing.getBestScore() && score > 0) {
            // 최고점 미갱신. 최고점과 같은 점수를 다시 내면 달성 시각을 지금으로 → 동점자 중 맨 위
            existing.setAchievedAt(at);
        }
        existing.setAttempts(existing.getAttempts() + 1);
        bestRepository.save(existing);
        return improved;
    }
}
