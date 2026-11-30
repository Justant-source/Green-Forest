package com.vgc.dto.timeroom;

import java.util.List;

public class TimeRoomRankingDto {
    public String questKey;
    public boolean locked;
    public int participants;
    public List<RankEntry> entries;
    public Long serverNowMs;
    public java.util.Map<Integer, Long> unlockedUntilMsByRank;  // 순위(1~3) -> 잠금 해제 만료(epoch ms). 해제된 순위만 포함

    public TimeRoomRankingDto(String questKey, boolean locked, int participants, List<RankEntry> entries) {
        this.questKey = questKey;
        this.locked = locked;
        this.participants = participants;
        this.entries = entries;
    }

    public TimeRoomRankingDto withUnlocks(java.util.Map<Integer, Long> unlocks) {
        this.unlockedUntilMsByRank = unlocks;
        this.serverNowMs = System.currentTimeMillis();
        return this;
    }

    public static class RankEntry {
        public int rank;
        public Long userId;
        public String nickname;
        public Integer score;  // null for ranks 1-3 unless unlocked
        public boolean me;
        public Integer sentCount;      // GOOD_WORDS 탭만: 덕담을 보낸 상대 수
        public Integer receivedCount;  // GOOD_WORDS 탭만: 덕담을 보내 준 사람 수

        public RankEntry(int rank, Long userId, String nickname, Integer score, boolean me) {
            this.rank = rank;
            this.userId = userId;
            this.nickname = nickname;
            this.score = score;
            this.me = me;
        }
    }
}
