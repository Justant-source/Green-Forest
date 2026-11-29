package com.vgc.dto.timeroom;

/**
 * 덕담을 보낼 수 있는 동료 정보 (일반 사용자용: 닉네임만 표시)
 */
public class WishTargetResponse {
    private Long id;
    private String nickname;
    private boolean alreadySent;

    public WishTargetResponse(Long id, String nickname, boolean alreadySent) {
        this.id = id;
        this.nickname = nickname;
        this.alreadySent = alreadySent;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }
    public boolean isAlreadySent() { return alreadySent; }
    public void setAlreadySent(boolean alreadySent) { this.alreadySent = alreadySent; }
}
