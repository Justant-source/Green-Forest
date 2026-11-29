package com.vgc.dto.timeroom;

import java.util.List;

public class TimeRoomRankingDto {
    public String questKey;
    public boolean locked;
    public int participants;
    public List<RankEntry> entries;
    public Long serverNowMs;
    public Long unlockedUntilMs;  // 1~3위 점수 잠금 해제 만료(epoch ms), 잠겨 있으면 null

    public TimeRoomRankingDto(String questKey, boolean locked, int participants, List<RankEntry> entries) {
        this.questKey = questKey;
        this.locked = locked;
        this.participants = participants;
        this.entries = entries;
    }

    public TimeRoomRankingDto withUnlockedUntil(Long ms) {
        this.unlockedUntilMs = ms;
        this.serverNowMs = System.currentTimeMillis();
        return this;
    }

    public static class RankEntry {
        public int rank;
        public Long userId;
        public String nickname;
        public Integer score;  // null for ranks 1-3 unless unlocked
        public boolean me;

        public RankEntry(int rank, Long userId, String nickname, Integer score, boolean me) {
            this.rank = rank;
            this.userId = userId;
            this.nickname = nickname;
            this.score = score;
            this.me = me;
        }
    }
}
