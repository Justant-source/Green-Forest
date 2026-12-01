package com.vgc.entity.timeroom;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * 2등 점수 조회, 내 순위 조회 등 랭킹 조회 기록.
 * kind: RANK1|RANK2|RANK3 (MySQL ENUM)
 */
@Entity
@Table(name = "time_room_rank_views", indexes = {
    @Index(name = "idx_time_room_rank_views_event_user", columnList = "event_id, user_id"),
    @Index(name = "idx_time_room_rank_views_viewed_at", columnList = "viewed_at")
})
public class TimeRoomRankView {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "kind", nullable = false, columnDefinition = "enum('RANK1','RANK2','RANK3')")
    private String kind;

    @Column(name = "quest_key", length = 50)
    private String questKey;

    @Column(name = "cost_drops", nullable = false)
    private int costDrops;

    @Column(name = "viewed_at", nullable = false)
    private LocalDateTime viewedAt;

    @Column(name = "idempotency_key", length = 100)
    private String idempotencyKey;

    /** 조회 시점 결과 스냅샷(같은 Idempotency-Key 재요청에 그대로 돌려주기 위함). */
    @Column(name = "result_score")
    private Integer resultScore;

    @Column(name = "result_rank")
    private Integer resultRank;

    @Column(name = "result_total")
    private Integer resultTotal;

    public TimeRoomRankView() {}

    public TimeRoomRankView(Long eventId, Long userId, String kind, String questKey,
                           int costDrops, LocalDateTime viewedAt) {
        this.eventId = eventId;
        this.userId = userId;
        this.kind = kind;
        this.questKey = questKey;
        this.costDrops = costDrops;
        this.viewedAt = viewedAt;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getEventId() { return eventId; }
    public void setEventId(Long eventId) { this.eventId = eventId; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getKind() { return kind; }
    public void setKind(String kind) { this.kind = kind; }
    public String getQuestKey() { return questKey; }
    public void setQuestKey(String questKey) { this.questKey = questKey; }
    public int getCostDrops() { return costDrops; }
    public void setCostDrops(int costDrops) { this.costDrops = costDrops; }
    public LocalDateTime getViewedAt() { return viewedAt; }
    public void setViewedAt(LocalDateTime viewedAt) { this.viewedAt = viewedAt; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
    public Integer getResultScore() { return resultScore; }
    public void setResultScore(Integer v) { this.resultScore = v; }
    public Integer getResultRank() { return resultRank; }
    public void setResultRank(Integer v) { this.resultRank = v; }
    public Integer getResultTotal() { return resultTotal; }
    public void setResultTotal(Integer v) { this.resultTotal = v; }
}
