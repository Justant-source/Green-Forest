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
}
