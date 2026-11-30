package com.vgc.dto.timeroom;

import java.time.LocalDateTime;

/**
 * 덕담 응답 (일반 사용자용: 닉네임만 표시)
 */
public class WishResponse {
    private Long id;
    private Long fromUserId;
    private String fromUserNickname;
    private Long toUserId;
    private String toUserNickname;
    private String message;
    private LocalDateTime createdAt;
    private LocalDateTime readAt;
    /** AI 채점 상태 (PENDING/GRADING/DONE/FAILED). 받은 덕담 응답에서는 null */
    private String aiStatus;
    /** 덕담 점수 (150 + 가산). 받은 덕담 응답에서는 null */
    private Integer points;
    /** AI 채점 기준 통과 여부. DONE 이거나 관리자 조정이 있을 때만 채움 */
    private AiCriteria aiCriteria;
    /** AI 한 줄 평. DONE 이거나 관리자 조정이 있을 때만 채움 */
    private String aiComment;

    public WishResponse() {}

    public WishResponse(Long id, Long fromUserId, String fromUserNickname,
                        Long toUserId, String toUserNickname,
                        String message, LocalDateTime createdAt) {
        this.id = id;
        this.fromUserId = fromUserId;
        this.fromUserNickname = fromUserNickname;
        this.toUserId = toUserId;
        this.toUserNickname = toUserNickname;
        this.message = message;
        this.createdAt = createdAt;
        this.readAt = null;
    }

    public WishResponse(Long id, Long fromUserId, String fromUserNickname,
                        Long toUserId, String toUserNickname,
                        String message, LocalDateTime createdAt, LocalDateTime readAt) {
        this.id = id;
        this.fromUserId = fromUserId;
        this.fromUserNickname = fromUserNickname;
        this.toUserId = toUserId;
        this.toUserNickname = toUserNickname;
        this.message = message;
        this.createdAt = createdAt;
        this.readAt = readAt;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getFromUserId() { return fromUserId; }
    public void setFromUserId(Long fromUserId) { this.fromUserId = fromUserId; }
    public String getFromUserNickname() { return fromUserNickname; }
    public void setFromUserNickname(String fromUserNickname) { this.fromUserNickname = fromUserNickname; }
    public Long getToUserId() { return toUserId; }
    public void setToUserId(Long toUserId) { this.toUserId = toUserId; }
    public String getToUserNickname() { return toUserNickname; }
    public void setToUserNickname(String toUserNickname) { this.toUserNickname = toUserNickname; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getReadAt() { return readAt; }
    public void setReadAt(LocalDateTime readAt) { this.readAt = readAt; }

    public String getAiStatus() { return aiStatus; }
    public void setAiStatus(String aiStatus) { this.aiStatus = aiStatus; }
    public Integer getPoints() { return points; }
    public void setPoints(Integer points) { this.points = points; }
    public AiCriteria getAiCriteria() { return aiCriteria; }
    public void setAiCriteria(AiCriteria aiCriteria) { this.aiCriteria = aiCriteria; }
    public String getAiComment() { return aiComment; }
    public void setAiComment(String aiComment) { this.aiComment = aiComment; }

    /** 4개 기준별 획득 가산점 (보낸 사람 본인에게만 노출). 최대 episode 20, specific 15, impact 10, tailoredWish 5 */
    public record AiCriteria(int episode, int specific, int impact, int tailoredWish) {}
}
