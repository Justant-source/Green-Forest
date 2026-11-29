package com.vgc.dto.timeroom;

/**
 * 덕담을 보낼 수 있는 동료 정보 (대상 선택은 실명으로 하므로 실명 포함)
 */
public class WishTargetResponse {
    private Long id;
    private String nickname;
    private String name;
    private boolean alreadySent;

    public WishTargetResponse(Long id, String nickname, String name, boolean alreadySent) {
        this.id = id;
        this.nickname = nickname;
        this.name = name;
        this.alreadySent = alreadySent;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public boolean isAlreadySent() { return alreadySent; }
    public void setAlreadySent(boolean alreadySent) { this.alreadySent = alreadySent; }
}
