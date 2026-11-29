package com.vgc.dto.timeroom;

/**
 * 덕담 전송 요청
 */
public class WishRequest {
    private Long toUserId;
    private String message;

    public WishRequest() {}

    public WishRequest(Long toUserId, String message) {
        this.toUserId = toUserId;
        this.message = message;
    }

    public Long getToUserId() { return toUserId; }
    public void setToUserId(Long toUserId) { this.toUserId = toUserId; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
}
